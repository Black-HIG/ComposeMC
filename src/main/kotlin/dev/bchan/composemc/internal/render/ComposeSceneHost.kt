@file:OptIn(
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.ui.InternalComposeUiApi::class,
)
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package dev.bchan.composemc.internal.render

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.mojang.blaze3d.systems.RenderSystem
import kotlin.math.roundToInt
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gl.RenderPipelines
import net.minecraft.client.gui.DrawContext
import dev.bchan.composemc.HostDrawLayer
import dev.bchan.composemc.LocalDrawLayers
import dev.bchan.composemc.LocalUnderlays
import dev.bchan.composemc.LocalUiObservations
import dev.bchan.composemc.graphics.GpuWarmup
import dev.bchan.composemc.UiObservations

internal data class ComposeHostBounds(val x: Int, val y: Int, val width: Int, val height: Int)

/** A rendering mechanism; input, display conditions and lifetime belong to its caller. */
internal class ComposeSceneHost(
    private val client: () -> MinecraftClient,
    private val platformContext: PlatformContext = PlatformContext.Empty(),
    private val motionDurationScale: () -> Float = { 1f },
    private val content: @Composable () -> Unit,
) : AutoCloseable {
    var scene: ComposeScene? = null
        private set

    var context: MinecraftSkiaContextOwner.BorrowedContext? = null
        private set

    var target: ComposeRenderTarget? = null
    var bounds = ComposeHostBounds(0, 0, 1, 1)
        private set

    private var forceRecreate = false
    private var retainSceneOnRecreate = true
    private val underlays = linkedSetOf<HostDrawLayer>()
    private val drawLayers = linkedSetOf<HostDrawLayer>()
    private val observations = UiObservations()

    fun recreate(retainScene: Boolean = true) {
        RenderSystem.assertOnRenderThread()
        forceRecreate = true
        retainSceneOnRecreate = retainScene
    }

    fun ensure(requested: ComposeHostBounds) {
        RenderSystem.assertOnRenderThread()
        val mc = client()
        bounds =
            requested.copy(
                width = requested.width.coerceAtLeast(1),
                height = requested.height.coerceAtLeast(1),
            )
        val scale = mc.window.scaleFactor.toFloat()
        val pixelWidth = (bounds.width * scale).roundToInt().coerceAtLeast(1)
        val pixelHeight = (bounds.height * scale).roundToInt().coerceAtLeast(1)
        val old = target
        if (
            !forceRecreate &&
                old != null &&
                old.pixelWidth == pixelWidth &&
                old.pixelHeight == pixelHeight &&
                old.scale == scale
        )
            return
        val oldScene = scene
        val replacementScene =
            if (retainSceneOnRecreate && oldScene != null) oldScene
            else
                CanvasLayersComposeScene(
                        density = Density(scale),
                        layoutDirection = LayoutDirection.Ltr,
                        size = IntSize(pixelWidth, pixelHeight),
                        coroutineContext =
                            MinecraftCoroutineDispatcher(mc) +
                                object : MotionDurationScale {
                                    override val scaleFactor
                                        get() = motionDurationScale()
                                },
                        platformContext = platformContext,
                        invalidate = {},
                    )
                    .also {
                        try {
                            it.setContent {
                                CompositionLocalProvider(
                                    LocalDrawLayers provides drawLayers,
                                    LocalUnderlays provides underlays,
                                    LocalUiObservations provides observations,
                                ) {
                                    content()
                                }
                            }
                        } catch (failure: Throwable) {
                            closeScene(it)
                            throw failure
                        }
                    }
        val oldDensity = replacementScene.density
        val oldSize = replacementScene.size
        try {
            val borrowed = context ?: MinecraftSkiaContextOwner.borrow().also { context = it }
            replacementScene.density = Density(scale)
            replacementScene.size = IntSize(pixelWidth, pixelHeight)
            val replacement =
                ComposeRenderTarget(
                    mc,
                    pixelWidth,
                    pixelHeight,
                    scale,
                    replacementScene,
                    borrowed,
                    { bounds.x },
                    { bounds.y },
                )
            scene = replacementScene
            target = replacement
            forceRecreate = false
            retainSceneOnRecreate = true
            old?.let(ComposeResourceRetirement::retire)
            if (oldScene != null && oldScene !== replacementScene) closeScene(oldScene)
        } catch (failure: Throwable) {
            if (replacementScene !== oldScene) closeScene(replacementScene)
            else {
                replacementScene.density = oldDensity
                replacementScene.size = oldSize
            }
            throw failure
        }
    }

    fun draw(drawContext: DrawContext, tint: Int = -1) {
        val value = target ?: return
        GpuWarmup.frame()
        observations.sample(System.nanoTime())
        Snapshot.sendApplyNotifications()
        value.render()
        underlays.forEach { it.draw(drawContext, bounds.x, bounds.y, value.scale) }
        ComposeResourceRetirement.sampled(value)
        drawContext.drawTexture(
            RenderPipelines.GUI_TEXTURED_PREMULTIPLIED_ALPHA,
            value.textureId,
            bounds.x,
            bounds.y,
            0f,
            0f,
            bounds.width,
            bounds.height,
            value.pixelWidth,
            value.pixelHeight,
            value.pixelWidth,
            value.pixelHeight,
            tint,
        )
        drawLayers.forEach { it.draw(drawContext, bounds.x, bounds.y, value.scale) }
    }

    override fun close() {
        RenderSystem.assertOnRenderThread()
        scene?.let(::closeScene)
        scene = null
        target?.let(ComposeResourceRetirement::retire)
        target = null
        context = null
        forceRecreate = false
        retainSceneOnRecreate = true
    }

    private fun closeScene(value: ComposeScene) {
        value.close()
    }
}

/** DrawContext queues sampling until GuiRenderer submits it; keep those textures alive. */
internal object ComposeResourceRetirement {
    private val sampled = mutableSetOf<ComposeRenderTarget>()
    private val retired = mutableSetOf<ComposeRenderTarget>()

    fun sampled(target: ComposeRenderTarget) {
        sampled += target
    }

    fun retire(target: ComposeRenderTarget) {
        if (target in sampled) retired += target else target.close()
    }

    fun submitted() {
        RenderSystem.assertOnRenderThread()
        sampled.clear()
        val closing = retired.toList()
        retired.clear()
        closing.forEach { it.close() }
    }
}
