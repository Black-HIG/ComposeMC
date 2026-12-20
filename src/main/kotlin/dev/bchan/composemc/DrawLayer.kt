package dev.bchan.composemc

import androidx.compose.runtime.*
import net.minecraft.client.gui.DrawContext

/** Draw native primitives after the Compose texture, using the host origin and pixel density. */
@Composable
fun DrawLayer(draw: (context: DrawContext, originX: Int, originY: Int, density: Float) -> Unit) {
    RegisterLayer(LocalDrawLayers.current, draw)
}

/** Minecraft textures below Compose controls and item overlays. */
@Composable
fun DrawUnderlay(draw: (DrawContext, Int, Int, Float) -> Unit) {
    RegisterLayer(LocalUnderlays.current, draw)
}

@Composable
private fun RegisterLayer(layers: MutableSet<HostDrawLayer>, draw: (DrawContext, Int, Int, Float) -> Unit) {
    val current by rememberUpdatedState(draw)
    DisposableEffect(layers) {
        val layer = HostDrawLayer { context, x, y, density -> current(context, x, y, density) }
        layers += layer
        onDispose { layers -= layer }
    }
}

internal fun interface HostDrawLayer {
    fun draw(context: DrawContext, originX: Int, originY: Int, density: Float)
}

internal val LocalDrawLayers =
    staticCompositionLocalOf<MutableSet<HostDrawLayer>> {
        error("DrawLayer requires a Minecraft Compose host")
    }


internal val LocalUnderlays = staticCompositionLocalOf<MutableSet<HostDrawLayer>> {
    error("DrawUnderlay requires a Minecraft Compose host")
}
