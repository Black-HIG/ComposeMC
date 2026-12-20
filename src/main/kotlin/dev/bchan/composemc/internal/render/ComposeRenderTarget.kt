@file:OptIn(
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.ui.InternalComposeUiApi::class,
)
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package dev.bchan.composemc.internal.render

import dev.bchan.composemc.graphics.GlStateScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.scene.ComposeScene
import com.mojang.blaze3d.systems.RenderSystem
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.exp
import net.minecraft.client.MinecraftClient
import net.minecraft.util.Identifier
import org.jetbrains.skia.*
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL30

/** Owns one target's texture, registration, FBO, backend target and Surface as a unit. */
internal class ComposeRenderTarget(
    private val client: MinecraftClient,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val scale: Float,
    private val scene: ComposeScene,
    /** Borrowed from the GL-context owner; this target never closes it. */
    private val context: MinecraftSkiaContextOwner.BorrowedContext,
    private val originX: () -> Int,
    private val originY: () -> Int,
) : AutoCloseable {
    companion object {
        private val nextTexture = AtomicInteger()
        const val WHEEL_DECAY_SECONDS = 0.075f
        const val WHEEL_DISTANCE_PER_TICK = 1.6f
        const val MAX_WHEEL_FRAME_SECONDS = 0.050f
        const val WHEEL_EPSILON = 0.001f
    }

    val textureId: Identifier =
        Identifier.of("composemc", "compose/target_${nextTexture.incrementAndGet()}")
    private val texture: SharedMinecraftTexture
    private val framebuffer: Int
    private val backendTarget: BackendRenderTarget
    private val surface: Surface
    private var closed = false
    private var rendered = false
    private var wheelVelocityX = 0f
    private var wheelVelocityY = 0f
    private var wheelGuiX = 0
    private var wheelGuiY = 0
    private var lastWheelFrameNanos = 0L

    init {
        RenderSystem.assertOnRenderThread()
        var localTexture: SharedMinecraftTexture? = null
        var localFramebuffer = 0
        var localBackend: BackendRenderTarget? = null
        var localSurface: Surface? = null
        var registered = false

        var state: GlStateScope.State? = null
        try {

            localTexture = SharedMinecraftTexture(pixelWidth, pixelHeight)
            client.textureManager.registerTexture(textureId, localTexture)
            registered = true
            state = GlStateScope.State.capture()
            context.get().resetGLAll()

            localFramebuffer = GL30.glGenFramebuffers()
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, localFramebuffer)
            GL30.glFramebufferTexture2D(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D,
                localTexture.glId,
                0,
            )
            check(
                GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE
            ) {
                "Compose framebuffer is incomplete"
            }

            localBackend =
                BackendRenderTarget.makeGL(
                    pixelWidth,
                    pixelHeight,
                    0,
                    0,
                    localFramebuffer,
                    FramebufferFormat.GR_GL_RGBA8,
                )

            localSurface =
                checkNotNull(
                    Surface.makeFromBackendRenderTarget(
                        context.get(),
                        localBackend,
                        SurfaceOrigin.TOP_LEFT,
                        SurfaceColorFormat.RGBA_8888,
                        ColorSpace.sRGB,
                    )
                ) {
                    "Skia could not wrap the Minecraft offscreen framebuffer"
                }
            texture = localTexture
            framebuffer = localFramebuffer
            backendTarget = localBackend
            surface = localSurface
        } catch (failure: Throwable) {
            localSurface?.close()
            localBackend?.close()
            if (localFramebuffer != 0) GL30.glDeleteFramebuffers(localFramebuffer)
            if (registered) client.textureManager.destroyTexture(textureId)
            else localTexture?.close()

            throw failure
        } finally {
            state?.restore()
            context.get().resetGLAll()
        }
    }

    fun render() {
        RenderSystem.assertOnRenderThread()
        check(!closed) { "Compose render target $textureId is closed" }
        dispatchWheelMotion(System.nanoTime())
        if (rendered && !scene.hasInvalidations()) {
            return
        }
        val directContext = context.get()
        GlStateScope.render(directContext) {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer)
            GL11.glViewport(0, 0, pixelWidth, pixelHeight)
            surface.canvas.clear(Color.TRANSPARENT)
            scene.render(surface.canvas.asComposeCanvas(), System.nanoTime())
            surface.flushAndSubmit()
        }
        rendered = true
    }

    fun pointer(
        type: PointerEventType,
        guiX: Float,
        guiY: Float,
        buttons: Int,
        changedButton: Int? = null,
    ) {
        check(!closed) { "Compose render target $textureId is closed" }
        scene.sendPointerEvent(
            type,
            Offset((guiX - originX()) * scale, (guiY - originY()) * scale),
            type = PointerType.Mouse,
            buttons = PointerButtons(buttons),
            button =
                when (changedButton) {
                    0 -> PointerButton.Primary
                    1 -> PointerButton.Secondary
                    2 -> PointerButton.Tertiary
                    3 -> PointerButton.Back
                    4 -> PointerButton.Forward
                    else -> null
                },
        )
    }

    fun scroll(guiX: Int, guiY: Int, horizontal: Double, vertical: Double) {
        check(!closed) { "Compose render target $textureId is closed" }
        // GLFW delivers the physical wheel delta directly. Keep that continuous signal and
        // integrate it on render frames so repeated wheel ticks accelerate and release decays.
        wheelGuiX = guiX
        wheelGuiY = guiY
        wheelVelocityX += horizontal.toFloat() * WHEEL_DISTANCE_PER_TICK / WHEEL_DECAY_SECONDS
        wheelVelocityY += -vertical.toFloat() * WHEEL_DISTANCE_PER_TICK / WHEEL_DECAY_SECONDS
    }

    fun cancelInput() {
        scene.cancelPointerInput()
        pointer(PointerEventType.Exit, 0f, 0f, 0)
        wheelVelocityX = 0f
        wheelVelocityY = 0f
        lastWheelFrameNanos = 0L
    }

    private fun dispatchWheelMotion(nowNanos: Long) {
        if (wheelVelocityX == 0f && wheelVelocityY == 0f) {
            lastWheelFrameNanos = 0L
            return
        }
        val previousNanos = lastWheelFrameNanos
        lastWheelFrameNanos = nowNanos
        if (previousNanos == 0L) return
        val elapsedSeconds =
            ((nowNanos - previousNanos) / 1_000_000_000.0)
                .toFloat()
                .coerceIn(0.001f, MAX_WHEEL_FRAME_SECONDS)
        val decay = exp((-elapsedSeconds / WHEEL_DECAY_SECONDS).toDouble()).toFloat()
        val horizontal = wheelVelocityX * WHEEL_DECAY_SECONDS * (1f - decay)
        val vertical = wheelVelocityY * WHEEL_DECAY_SECONDS * (1f - decay)
        wheelVelocityX *= decay
        wheelVelocityY *= decay
        if (
            kotlin.math.abs(horizontal) < WHEEL_EPSILON && kotlin.math.abs(vertical) < WHEEL_EPSILON
        ) {
            wheelVelocityX = 0f
            wheelVelocityY = 0f
            return
        }
        scene.sendPointerEvent(
            PointerEventType.Scroll,
            Offset((wheelGuiX - originX()) * scale, (wheelGuiY - originY()) * scale),
            scrollDelta = Offset(horizontal, vertical),
            type = PointerType.Mouse,
            buttons = PointerButtons(0),
        )
    }

    override fun close() {
        RenderSystem.assertOnRenderThread()
        if (closed) return
        closed = true
        wheelVelocityX = 0f
        wheelVelocityY = 0f

        surface.close()
        backendTarget.close()
        GL30.glDeleteFramebuffers(framebuffer)
        client.textureManager.destroyTexture(textureId)
    }
}
