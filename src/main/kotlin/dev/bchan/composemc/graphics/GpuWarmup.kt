package dev.bchan.composemc.graphics

import com.mojang.blaze3d.systems.RenderSystem
import org.jetbrains.skia.*
import dev.bchan.composemc.internal.render.MinecraftSkiaContextOwner

/**
 * A SkSL runtime shader. Registration only queues it: [GpuWarmup] parses the SkSL and makes the
 * driver build the GPU program later, one program per client tick, so nothing stalls a frame.
 * Using it before warmup reached it still works; it then compiles synchronously on first use.
 */
class GpuShader internal constructor(
    val name: String,
    val source: String,
    internal val children: List<String>,
    internal val colorType: ColorType,
) {
    private var compiled: RuntimeEffect? = null

    /** True once the GPU program exists, so drawing with it cannot hitch. */
    var isReady = false
        internal set

    val effect: RuntimeEffect
        get() = compiled ?: RuntimeEffect.makeForShader(source).also { compiled = it }

    private var reusable: RuntimeShaderBuilder? = null

    /** One builder per shader, reused every frame; uniforms are copied by makeShader. */
    val builder: RuntimeShaderBuilder
        get() = reusable ?: RuntimeShaderBuilder(effect).also { reusable = it }
}

/** Resources available to warmup work: the shared context and small scratch targets. */
class GpuWarmupScope internal constructor(val context: DirectContext) {
    private val targets = mutableMapOf<ColorType, Surface?>()
    private var dummy: Image? = null

    /** A 16x16 render target, or null when the GPU cannot render this color type. */
    fun scratch(colorType: ColorType = ColorType.RGBA_8888): Surface? =
        targets.getOrPut(colorType) {
            Surface.makeRenderTarget(context, false, ImageInfo(16, 16, colorType, ColorAlphaType.PREMUL))
        }

    /** A tiny image shader standing in for child inputs. */
    fun dummyShader(): Shader {
        val image = dummy ?: run {
            val bitmap = Bitmap().apply { allocN32Pixels(2, 2) }
            Image.makeFromBitmap(bitmap).also { bitmap.close(); dummy = it }
        }
        return image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR, null)
    }

    internal fun close() {
        targets.values.forEach { it?.close() }
        dummy?.close()
    }
}

/**
 * Silent, incremental GPU warmup. One task runs per client tick after the loading overlay closes;
 * a visible screen that still waits can [hurry] the queue to one task per rendered frame.
 */
object GpuWarmup {
    private class Task(val name: String, val run: GpuWarmupScope.() -> Unit)

    private val queue = ArrayDeque<Task>()
    private var hurryUntil = 0L
    private var scope: GpuWarmupScope? = null
    private val log = org.slf4j.LoggerFactory.getLogger("ComposeMC/GpuWarmup")
    private var batchStart = 0L
    private var batchFirst = 0
    private var busyNanos = 0L
    private var slowestNanos = 0L
    private var slowest = ""

    var total = 0
        private set
    var completed = 0
        private set

    val isComplete: Boolean
        get() = queue.isEmpty()

    /** Fraction of registered work done; 1 when nothing is pending. */
    val progress: Float
        get() = if (total == 0) 1f else completed.toFloat() / total

    fun shader(
        name: String,
        source: String,
        children: List<String> = emptyList(),
        colorType: ColorType = ColorType.RGBA_8888,
    ): GpuShader {
        val shader = GpuShader(name, source, children, colorType)
        enqueue("shader:$name") {
            val effect = shader.effect
            val target = scratch(shader.colorType) ?: scratch()
            if (target != null) {
                val builder = RuntimeShaderBuilder(effect)
                try {
                    shader.children.forEach { builder.child(it, dummyShader()) }
                    builder.makeShader(null).use { compiled ->
                        Paint().use { paint ->
                            paint.shader = compiled
                            target.canvas.drawRect(Rect.makeWH(16f, 16f), paint)
                        }
                    }
                    target.flushAndSubmit()
                } finally {
                    builder.close()
                }
            }
            shader.isReady = true
        }
        return shader
    }

    /** Queue arbitrary GPU work, e.g. running a pipeline once at a tiny size. */
    fun task(name: String, run: GpuWarmupScope.() -> Unit) = enqueue(name, run)

    private fun enqueue(name: String, run: GpuWarmupScope.() -> Unit) {
        queue.addLast(Task(name, run))
        total++
    }

    /** Ask for one task per rendered frame for the next second (a screen is waiting). */
    fun hurry() {
        if (!isComplete) hurryUntil = System.nanoTime() + 1_000_000_000L
    }

    /** Client tick: at most one task. */
    internal fun tick() = runOne()

    /** Render frame: only while hurried. */
    internal fun frame() {
        if (queue.isNotEmpty() && System.nanoTime() < hurryUntil) runOne()
    }

    private fun runOne() {
        val task = queue.removeFirstOrNull() ?: return
        RenderSystem.assertOnRenderThread()
        val context = MinecraftSkiaContextOwner.borrow().get()
        val scratch = scope ?: GpuWarmupScope(context).also { scope = it }
        val start = System.nanoTime()
        if (batchStart == 0L) {
            batchStart = start
            batchFirst = completed
        }
        try {
            GlStateScope.render(context) { scratch.run(task.run) }
        } catch (failure: Throwable) {
            // A broken shader must surface in logs, not block every later task.
            log.error("GPU warmup task {} failed", task.name, failure)
        } finally {
            completed++
            val took = System.nanoTime() - start
            busyNanos += took
            if (took > slowestNanos) {
                slowestNanos = took
                slowest = task.name
            }
            if (queue.isEmpty()) {
                scratch.close()
                scope = null
                // one summary per batch; single late uploads (e.g. a quality switch) stay at debug
                val batch = completed - batchFirst
                if (batch > 1) log.info(
                    "GPU warmup: {} tasks, {} ms busy over {} ms; slowest {} ({} ms)",
                    batch, busyNanos / 1_000_000, (System.nanoTime() - batchStart) / 1_000_000,
                    slowest, slowestNanos / 1_000_000,
                )
                batchStart = 0L
                busyNanos = 0L
                slowestNanos = 0L
            }
        }
    }
}
