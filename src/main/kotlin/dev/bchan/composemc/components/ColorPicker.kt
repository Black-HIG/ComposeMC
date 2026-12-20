@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.bchan.composemc.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import dev.bchan.composemc.ComposeFonts
import androidx.compose.ui.graphics.toArgb

/** The custom two-dimensional color surface uses Foundation gesture detectors. */
@Composable
private fun Modifier.selectColorPosition(onValue: (Offset) -> Unit): Modifier {
    val current by rememberUpdatedState(onValue)
    fun normalize(position: Offset, width: Int, height: Int) =
        current(
            Offset(
                (position.x / width.coerceAtLeast(1)).coerceIn(0f, 1f),
                (position.y / height.coerceAtLeast(1)).coerceIn(0f, 1f),
            )
        )
    return pointerInput(Unit) { detectTapGestures { normalize(it, size.width, size.height) } }
        .pointerInput(Unit) {
            detectDragGestures(onDragStart = { normalize(it, size.width, size.height) }) { change, _
                ->
                normalize(change.position, size.width, size.height)
                change.consume()
            }
        }
}

@Composable
private fun ColorBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier,
    track: DrawScope.() -> Unit,
) {
    Box(modifier.height(22.dp)) {
        Canvas(
            Modifier.matchParentSize().padding(horizontal = 10.dp, vertical = 3.dp),
            onDraw = track,
        )
        Slider(
            value,
            onValueChange,
            Modifier.fillMaxSize(),
            colors =
                SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                ),
        )
    }
}

@Composable
fun ColorPicker(
    value: Color,
    onValueChange: (Color) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Color",
    onClose: (() -> Unit)? = null,
) {
    val original = remember { java.awt.Color(value.toArgb(), true) }
    val onChange by rememberUpdatedState(onValueChange)
    val state = remember { ColorPickerState(original) { onChange(Color(it.rgb)) } }
    val argb = value.toArgb()
    if (state.color.rgb != argb) {
        SideEffect { state.sync(java.awt.Color(argb, true)) }
    }
    var hex by remember(state.color) { mutableStateOf(state.hex) }
    Column(
        modifier
            .width(224.dp)
            .then(if (LocalMinecraftItems.current != null) Modifier.blockMinecraftItems() else Modifier)
            .consumeClicks()
            .controlSurface(UiTheme.panel)
            .border(1.dp, UiTheme.border, UiTheme.shape)
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label(title, Modifier.weight(1f), bold = true, size = 10)
            if (onClose != null) Action("×", onClick = onClose)
        }
        Canvas(
            Modifier.fillMaxWidth()
                .height(72.dp)
                .selectColorPosition { state.hsv(s = it.x, v = 1f - it.y) }
        ) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.White, Color.hsv(state.hue * 360f, 1f, 1f)))
            )
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val marker =
                Offset(state.saturation * size.width, (1f - state.brightness) * size.height)
            drawCircle(Color.Black, 5f, marker, style = Stroke(3f))
            drawCircle(Color.White, 5f, marker, style = Stroke(1.5f))
        }
        ColorBar(
            state.hue,
            { state.hsv(h = it) },
            Modifier.fillMaxWidth(),
        ) {
            drawRect(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }))
        }
        ColorBar(
            state.color.alpha / 255f,
            { state.channel(3, (it * 255).roundToInt()) },
            Modifier.fillMaxWidth(),
        ) {
            checkerboard(size)
            val rgb = Color(state.color.rgb).copy(alpha = 1f)
            drawRect(Brush.horizontalGradient(listOf(rgb.copy(alpha = 0f), rgb)))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(original, state.color).forEachIndexed {
                index,
                color ->
                Column(Modifier.weight(1f)) {
                    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                        checkerboard(size)
                        drawRect(Color(color.rgb))
                    }
                    Label(
                        listOf("Original", "Current")[index],
                        color = UiTheme.muted,
                        size = 9,
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(UiTheme.controlSpacing),
        ) {
            BasicTextField(
                hex,
                {
                    if (it.length <= 8 && it.all { ch -> ch.digitToIntOrNull(16) != null })
                        hex = it.uppercase()
                },
                Modifier.weight(1f)
                    .heightIn(min = UiTheme.controlHeight)
                    .controlSurface()
                    .padding(horizontal = 7.dp, vertical = 5.dp)
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.Enter) {
                            state.hex(hex)
                            true
                        } else false
                    },
                singleLine = true,
                cursorBrush = UiTheme.cursorBrush,
                textStyle =
                    TextStyle(
                        color = UiTheme.text,
                        fontFamily = ComposeFonts.defaultFamily,
                        fontSize = 11.sp,
                    ),
                decorationBox = { field ->
                    Row(horizontalArrangement = Arrangement.spacedBy(UiTheme.controlSpacing)) {
                        Label("#", color = UiTheme.muted)
                        Box(Modifier.weight(1f)) { field() }
                    }
                },
            )
            Action("Apply") { state.hex(hex) }
        }
        val channels =
            listOf(state.color.red, state.color.green, state.color.blue, state.color.alpha)
        channels.withIndex().chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (index, value) ->
                    key(index) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Label(
                                "RGBA"[index].toString(),
                                Modifier.width(8.dp),
                                color = UiTheme.muted,
                                size = 9,
                            )
                            ValueSlider(
                                value / 255f,
                                { state.channel(index, (it * 255).roundToInt()) },
                                Modifier.weight(1f),
                            )
                            var input by remember(value) { mutableStateOf(value.toString()) }
                            BasicTextField(
                                input,
                                {
                                    input = it.filter(Char::isDigit).take(3)
                                    input.toIntOrNull()?.let { v -> state.channel(index, v) }
                                },
                                Modifier.width(28.dp)
                                    .controlSurface()
                                    .padding(horizontal = 3.dp, vertical = 4.dp),
                                singleLine = true,
                                cursorBrush = UiTheme.cursorBrush,
                                textStyle =
                                    TextStyle(
                                        color = UiTheme.text,
                                        fontFamily = ComposeFonts.defaultFamily,
                                        fontSize = 9.sp,
                                    ),
                            )
                        }
                    }
                }
            }
        }
        Action("Restore") { state.rgba(original) }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.checkerboard(area: Size) {
    val cell = 6.dp.toPx()
    for (x in 0..(area.width / cell).toInt()) for (y in 0..(area.height / cell).toInt()) {
        drawRect(
            if ((x + y) % 2 == 0) Color(0xFFB5B9C0) else Color(0xFF6D7480),
            Offset(x * cell, y * cell),
            Size(minOf(cell, area.width - x * cell), minOf(cell, area.height - y * cell)),
        )
    }
}
