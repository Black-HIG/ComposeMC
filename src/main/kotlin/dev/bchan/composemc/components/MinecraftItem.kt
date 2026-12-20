package dev.bchan.composemc.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.item.ItemStack

// Native items are drawn after Compose, outside the popup's alpha layer.
internal val LocalItemReveal = compositionLocalOf { 1f }
internal val LocalMinecraftItems = staticCompositionLocalOf<ItemLayer?> { null }
internal val LocalMinecraftItemDepth = staticCompositionLocalOf { 0 }

/** Compose owns layout/clipping/lifetime; Minecraft owns resource-pack item models and glint. */
@Composable
fun MinecraftItem(stack: ItemStack, modifier: Modifier = Modifier, overlay: Boolean = true) {
    val layer =
        checkNotNull(LocalMinecraftItems.current) {
            "MinecraftItem requires ComposeMcTheme"
        }
    val entry = remember(layer) { ItemLayer.Entry() }
    val depth = LocalMinecraftItemDepth.current
    val reveal = LocalItemReveal.current
    DisposableEffect(entry) {
        layer.entries += entry
        onDispose { layer.entries -= entry }
    }
    SideEffect {
        entry.reveal = reveal
        entry.stack = stack
        entry.overlay = overlay
        entry.depth = depth
    }
    // A vanilla stack count can extend two pixels beyond the 16-pixel model.
    Box(modifier.size(18.dp).onGloballyPositioned { entry.clip = it.boundsInRoot() }) {
        Box(
            Modifier.size(16.dp).onGloballyPositioned {
                entry.bounds = it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = false)
            }
        )
    }
}

/** Floating foreground panels exclude underlying Minecraft item primitives. */
@Composable
fun Modifier.blockMinecraftItems(): Modifier {
    val layer = checkNotNull(LocalMinecraftItems.current)
    val region = remember(layer) { ItemLayer.Region() }
    region.depth = LocalMinecraftItemDepth.current
    DisposableEffect(region) {
        layer.occluders += region
        onDispose { layer.occluders -= region }
    }
    return onGloballyPositioned { region.bounds = it.boundsInRoot() }
}

internal class ItemLayer {
    class Entry {
        var stack = ItemStack.EMPTY
        var reveal = 1f
        var overlay = true
        var bounds = Rect.Zero
        var clip = Rect.Zero
        var depth = 0
    }

    class Region {
        var bounds = Rect.Zero
        var depth = 0
    }

    val entries = linkedSetOf<Entry>()
    val occluders = linkedSetOf<Region>()

    fun draw(context: DrawContext, originX: Int, originY: Int, density: Float) {
        if (entries.none { !it.stack.isEmpty }) return
        val mc = MinecraftClient.getInstance()
        context.createNewRootLayer()
        for (entry in entries.sortedBy { it.depth }) {
            val rect = entry.bounds
            if (entry.reveal <= 0f || entry.stack.isEmpty || rect.width <= 0 || rect.height <= 0) continue
            var clips = listOf(entry.clip)
            for (occluder in occluders) if (occluder.depth > entry.depth)
                clips = clips.flatMap { subtract(it, occluder.bounds) }
            val inset = rect.width * (1f - entry.reveal) / 2f
            val left = originX + (rect.left + inset) / density
            val top = originY + (rect.top + inset) / density
            val scale = rect.width * entry.reveal / density / 16f
            for (clip in clips) {
                if (clip.width <= 0 || clip.height <= 0) continue
                context.enableScissor(
                    floor(originX + clip.left / density).toInt(),
                    floor(originY + clip.top / density).toInt(),
                    ceil(originX + clip.right / density).toInt(),
                    ceil(originY + clip.bottom / density).toInt(),
                )
                context.matrices.pushMatrix()
                try {
                    context.matrices.translate(left, top)
                    context.matrices.scale(scale, scale)
                    context.drawItem(entry.stack, 0, 0)
                    if (entry.overlay) context.drawStackOverlay(mc.textRenderer, entry.stack, 0, 0)
                } finally {
                    context.matrices.popMatrix()
                    context.disableScissor()
                }
            }
        }
    }

    private fun subtract(source: Rect, cover: Rect): List<Rect> {
        if (!source.overlaps(cover)) return listOf(source)
        val cut = source.intersect(cover)
        return listOf(
                Rect(source.left, source.top, source.right, cut.top),
                Rect(source.left, cut.bottom, source.right, source.bottom),
                Rect(source.left, cut.top, cut.left, cut.bottom),
                Rect(cut.right, cut.top, source.right, cut.bottom),
            )
            .filter { it.width > 0 && it.height > 0 }
    }
}
