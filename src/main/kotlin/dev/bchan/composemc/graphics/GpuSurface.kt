package dev.bchan.composemc.graphics

import org.jetbrains.skia.*
import dev.bchan.composemc.internal.render.MinecraftSkiaContextOwner

/**
 * Access to the Skia GPU context shared by every Compose host. Render thread only. Custom passes
 * drawn from a Compose draw lambda should stay on Skia (surfaces, runtime shaders, image filters);
 * raw GL there would run before Skia flushes the recorded work.
 */
object SkiaGpu {
    val context: DirectContext
        get() = MinecraftSkiaContextOwner.borrow().get()
}

/**
 * A reusable offscreen GPU surface that is reallocated only when its size changes. Prefers
 * [preferred] (half float by default, for HDR intermediate passes) and falls back to 8-bit.
 */
class GpuSurface(
    private val preferred: ColorType = ColorType.RGBA_F16,
    private val fallback: ColorType = ColorType.RGBA_8888,
) : AutoCloseable {
    var surface: Surface? = null
        private set
    var width = 0
        private set
    var height = 0
        private set
    var colorType: ColorType = preferred
        private set

    private var preferredUnsupported = false

    /** Returns a surface of exactly [w] x [h], creating it when needed; null if allocation fails. */
    fun ensure(w: Int, h: Int): Surface? {
        val width = w.coerceAtLeast(1)
        val height = h.coerceAtLeast(1)
        surface?.let { if (this.width == width && this.height == height) return it }
        close()
        val context = SkiaGpu.context
        var created: Surface? = null
        if (!preferredUnsupported) {
            created = make(context, width, height, preferred)
            if (created == null) preferredUnsupported = true else colorType = preferred
        }
        if (created == null) {
            created = make(context, width, height, fallback)
            colorType = fallback
        }
        surface = created
        this.width = width
        this.height = height
        return created
    }

    private fun make(context: DirectContext, w: Int, h: Int, type: ColorType): Surface? =
        try {
            Surface.makeRenderTarget(context, false, ImageInfo(w, h, type, ColorAlphaType.PREMUL))
        } catch (_: RuntimeException) {
            null
        }

    override fun close() {
        surface?.close()
        surface = null
        width = 0
        height = 0
    }
}
