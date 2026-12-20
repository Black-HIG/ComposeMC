package dev.bchan.composemc.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.bchan.composemc.rememberObservedState

interface ComposeWorldOverlay {
    @Composable fun BoxScope.Overlay()
}

@Composable
fun BoxScope.WorldOverlays(overlays: Iterable<ComposeWorldOverlay>) {
    overlays.forEach { with(it) { Overlay() } }
}

@Composable
fun ProjectedLabel(x: Float, y: Float, text: String, color: Int, scale: Float = 1f) {
    val density = LocalDensity.current.density
    var width by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier.offset(x = (x - width * scale / 2).dp, y = (y - 6 * scale).dp)
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                transformOrigin = TransformOrigin(0f, 0f),
            )
    ) {
        Label(text, Modifier.onSizeChanged { width = it.width / density }, Color(color), size = 11)
    }
}

/** Only active world labels sample render-frame data, and unchanged projections reuse their UI. */
data class ProjectedText(
    val x: Float,
    val y: Float,
    val text: String,
    val color: Int,
    val scale: Float = 1f,
)

@Composable
fun ObservedWorldLabel(read: () -> ProjectedText?) {
    val label by rememberObservedState(intervalMillis = 0, read = read)
    label?.let { ProjectedLabel(it.x, it.y, it.text, it.color, it.scale) }
}
