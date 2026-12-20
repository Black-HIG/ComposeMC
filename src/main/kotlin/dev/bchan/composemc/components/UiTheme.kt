@file:OptIn(
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material.ExperimentalMaterialApi::class,
)

package dev.bchan.composemc.components

import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.onClick
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import dev.bchan.composemc.ComposeFonts
import dev.bchan.composemc.DrawLayer

data class ThemeOptions(
    val accent: Color = Color(0xff89b4ff),
    val panel: Color = Color(0xf51a202e),
    val elevated: Color = Color(0xFF202735),
    val border: Color = Color(0xFF354056),
    val text: Color = Color(0xFFF1F3FA),
    val muted: Color = Color(0xFF9DA9BE),
    val shape: RoundedCornerShape = RoundedCornerShape(7.dp),
    val customFont: Boolean = true,
    val textShadow: Boolean = false,
)

internal val LocalThemeOptions = staticCompositionLocalOf { ThemeOptions() }

@Composable
fun ComposeMcTheme(options: ThemeOptions = ThemeOptions(), content: @Composable () -> Unit) {
    val items = remember { ItemLayer() }
    DrawLayer(items::draw)
    val typography = remember { Typography(defaultFontFamily = ComposeFonts.defaultFamily) }
    CompositionLocalProvider(
        LocalThemeOptions provides options,
        LocalMinimumInteractiveComponentEnforcement provides false,
        LocalMinecraftItems provides items,
    ) {
        MaterialTheme(
            colors = darkColors(primary = options.accent, surface = UiTheme.panel, onSurface = UiTheme.text),
            typography = typography,
            content = content,
        )
    }
}

object UiTheme {
    val accent: Color @Composable get() = MaterialTheme.colors.primary
    val cursorBrush: Brush @Composable get() = SolidColor(accent)
    val panel @Composable get() = LocalThemeOptions.current.panel
    val elevated @Composable get() = LocalThemeOptions.current.elevated
    val border @Composable get() = LocalThemeOptions.current.border
    val text @Composable get() = LocalThemeOptions.current.text
    val muted @Composable get() = LocalThemeOptions.current.muted
    val shape @Composable get() = LocalThemeOptions.current.shape
    val controlSpacing = 4.dp
    val controlHeight = 26.dp
}

/** Clips content, selection and interaction feedback to the same rounded surface. */
@Composable
fun Modifier.controlSurface(color: Color = UiTheme.elevated): Modifier =
    clip(UiTheme.shape).background(color)

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = UiTheme.text,
    size: Int = 11,
    bold: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    fontFamily: FontFamily? = null,
) {
    val gui = LocalThemeOptions.current
    BasicText(
        text,
        modifier,
        style =
            TextStyle(
                color = color,
                fontSize = size.sp,
                fontFamily =
                    fontFamily
                        ?: if (gui.customFont) ComposeFonts.defaultFamily
                        else FontFamily.Monospace,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                shadow =
                    if (gui.textShadow) Shadow(Color.Black, Offset(0f, 1f), 2f) else null,
            ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

fun Modifier.secondaryClick(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    onClick(
        enabled = enabled,
        matcher = PointerMatcher.mouse(PointerButton.Secondary),
        onClick = onClick,
    )

fun Modifier.consumeClicks(): Modifier =
    onClick(
        matcher = PointerMatcher.Primary + PointerMatcher.mouse(PointerButton.Secondary),
        onClick = {},
    )

fun Modifier.controlBounds(session: UiSession, id: String): Modifier = onGloballyPositioned {
    session.recordBounds(id, it.boundsInRoot())
}

@Composable
fun Action(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    TextButton(
        onClick,
        modifier.defaultMinSize(minWidth = 1.dp, minHeight = UiTheme.controlHeight),
        shape = UiTheme.shape,
        colors =
            ButtonDefaults.textButtonColors(
                backgroundColor =
                    if (selected) UiTheme.accent.copy(alpha = 0.24f) else UiTheme.elevated
            ),
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Label(text, color = if (selected) UiTheme.accent else UiTheme.text)
    }
}

@Composable
fun ValueSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
) {
    Slider(
        value.coerceIn(range),
        onValueChange,
        modifier.height(22.dp),
        valueRange = range,
        colors =
            SliderDefaults.colors(
                thumbColor = UiTheme.accent,
                activeTrackColor = UiTheme.accent,
                inactiveTrackColor = UiTheme.elevated,
            ),
    )
}

@Composable
fun Modifier.describeOnHover(session: UiSession, description: String): Modifier {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    DisposableEffect(session, interactions, hovered, description) {
        if (hovered) session.showDescription(interactions, description)
        onDispose { session.hideDescription(interactions) }
    }
    return hoverable(interactions, enabled = description.isNotEmpty())
}

@Composable
fun Modifier.trackPointer(session: UiSession): Modifier {
    val density = LocalDensity.current.density
    return onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) {
        it.changes.firstOrNull()?.let { change ->
            session.pointerPosition = change.position / density
        }
    }
}

@Composable
fun HoverDescription(session: UiSession) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(session.description) {
        shown = false
        if (session.description.isNotEmpty()) {
            delay(450)
            shown = true
        }
    }
    if (!shown || session.description.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val x =
            (session.pointerPosition.x + 12).coerceIn(0f, (maxWidth.value - 220f).coerceAtLeast(0f))
        val y =
            (session.pointerPosition.y + 16).coerceIn(0f, (maxHeight.value - 60f).coerceAtLeast(0f))
        Label(
            session.description,
            Modifier.offset { IntOffset(x.dp.roundToPx(), y.dp.roundToPx()) }
                .widthIn(max = 220.dp)
                .background(UiTheme.elevated, UiTheme.shape)
                .border(1.dp, UiTheme.border, UiTheme.shape)
                .padding(7.dp),
            size = 10,
            maxLines = 4,
        )
    }
}
