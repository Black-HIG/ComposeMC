package dev.bchan.composemc.components

import androidx.compose.foundation.gestures.draggable2D
import androidx.compose.foundation.gestures.rememberDraggable2DState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** The draggable API owns coordinate conversion, clamping and the grab position. */
class WindowState(initial: Offset = Offset.Zero) {
    val initialPosition = initial
    var position by mutableStateOf(initial)
    private var maximum by mutableStateOf(Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY))
    val horizontal = axis(horizontal = true)
    val vertical = axis(horizontal = false)
    val visiblePosition: Offset
        get() = constrain(position)

    internal fun limit(viewport: Size, visibleSize: Size, boundHorizontally: Boolean) {
        maximum =
            Offset(
                if (boundHorizontally) (viewport.width - visibleSize.width).coerceAtLeast(0f)
                else Float.POSITIVE_INFINITY,
                (viewport.height - visibleSize.height).coerceAtLeast(0f),
            )
    }

    internal fun move(delta: Offset) {
        position = constrain(visiblePosition + delta)
    }

    private fun constrain(value: Offset) =
        Offset(value.x.coerceIn(0f, maximum.x), value.y.coerceIn(0f, maximum.y))

    private fun axis(horizontal: Boolean) =
        object : ReadWriteProperty<Any?, Float> {
            override fun getValue(thisRef: Any?, property: KProperty<*>) =
                if (horizontal) position.x else position.y

            override fun setValue(thisRef: Any?, property: KProperty<*>, value: Float) {
                position = if (horizontal) position.copy(x = value) else position.copy(y = value)
            }
        }
}

internal val LocalWindowViewport = compositionLocalOf {
    Size(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
}

@Composable
fun Modifier.windowPosition(
    state: WindowState,
    visibleSize: Size,
    boundHorizontally: Boolean = true,
): Modifier {
    val viewport = LocalWindowViewport.current
    SideEffect { state.limit(viewport, visibleSize, boundHorizontally) }
    return offset {
        val position = state.visiblePosition
        IntOffset(position.x.dp.roundToPx(), position.y.dp.roundToPx())
    }
}

@Composable
fun Modifier.draggable(
    state: WindowState,
    enabled: Boolean = true,
    onDragStarted: () -> Unit = {},
): Modifier {
    val density = LocalDensity.current.density
    val currentStart by rememberUpdatedState(onDragStarted)
    return draggable2D(
        state = rememberDraggable2DState { state.move(it / density) },
        enabled = enabled,
        onDragStarted = { currentStart() },
    )
}

@Composable
fun WindowCanvas(
    modifier: Modifier = Modifier,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val viewport =
            with(density) {
                Size(constraints.maxWidth.toDp().value, constraints.maxHeight.toDp().value)
            }
        CompositionLocalProvider(LocalWindowViewport provides viewport) {
            content()
        }
    }
}
