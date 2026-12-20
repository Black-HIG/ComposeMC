@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.bchan.composemc.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

interface UiPopup {
    val animated: Boolean get() = false
    val parent: UiPopup?
        get() = null

    @Composable fun BoxScope.Content(session: UiSession)
}

/** Any widget can supply a popup. Parents own their children and Escape closes the topmost. */
class PopupHostState {
    private val stack = mutableStateListOf<UiPopup>()
    // Closing menus leave the input stack immediately but keep their composition for the exit.
    internal val closing = mutableStateListOf<UiPopup>()
    internal val hasVisibleMenus get() = stack.isNotEmpty() || closing.isNotEmpty()
    private val hitAreas = mutableMapOf<UiPopup, Pair<Rect, Rect>>()
    val entries: List<UiPopup>
        get() = stack

    inline fun <reified T : UiPopup> find(): T? = entries.filterIsInstance<T>().lastOrNull()

    fun open(popup: UiPopup) {
        val parentIndex = popup.parent?.let(stack::indexOf) ?: -1
        if (popup.parent != null && parentIndex < 0) return
        stack.drop(parentIndex + 1).firstOrNull()?.let(::dismiss)
        closing.clear()
        stack += popup
    }

    fun dismiss(popup: UiPopup) {
        val index = stack.indexOf(popup)
        if (index < 0) return
        while (stack.size > index) {
            val removed = stack.removeAt(stack.lastIndex)
            hitAreas.remove(removed)
            if (removed.animated) {
                closing.add(0, removed)
            }
        }
    }

    fun back(): Boolean =
        stack.lastOrNull()?.let {
            dismiss(it)
            true
        } ?: false

    fun clear() {
        closing.clear()
        stack.clear()
        hitAreas.clear()
    }

    internal fun recordBounds(popup: UiPopup, menu: Rect, anchor: Rect) {
        if (popup in stack) hitAreas[popup] = menu to anchor
    }

    /** A child counts as inside its parent. Clicking a parent closes only its descendants. */
    internal fun press(position: Offset) {
        val inside = stack.indexOfLast { popup ->
            hitAreas[popup]?.let { (menu, anchor) ->
                menu.contains(position) || anchor.contains(position)
            } ?: true
        }
        stack.getOrNull(inside + 1)?.let(::dismiss)
    }
}

class MenuAnchor(initialBounds: Rect = Rect.Zero) {
    var bounds by mutableStateOf(initialBounds)
        internal set

    internal var attached by mutableStateOf(initialBounds != Rect.Zero)
}

@Composable
fun Modifier.menuAnchor(anchor: MenuAnchor): Modifier {
    val density = LocalDensity.current.density
    DisposableEffect(anchor) { onDispose { anchor.attached = false } }
    return onGloballyPositioned {
        val visibleBounds = it.boundsInRoot()
        anchor.attached = it.isAttached && visibleBounds.width > 0 && visibleBounds.height > 0
        anchor.bounds = visibleBounds.let { rect ->
            Rect(
                rect.left / density,
                rect.top / density,
                rect.right / density,
                rect.bottom / density,
            )
        }
    }
}

/** Root menus and submenus use the same positioning and lifetime rules. */
class AnchoredMenu<T>(
    val value: T,
    override val parent: UiPopup,
    private val anchor: MenuAnchor,
    private val width: Float,
    private val content: @Composable (UiSession) -> Unit,
) : UiPopup {
    @Composable
    override fun BoxScope.Content(session: UiSession) {
        AnchoredPopup(this@AnchoredMenu, session, anchor, width, "menu") { content(session) }
    }
}

@Composable
fun AnchoredPopup(
    popup: UiPopup,
    session: UiSession,
    anchor: MenuAnchor,
    preferredWidth: Float,
    boundsId: String,
    content: @Composable () -> Unit,
) {
    val viewport = LocalWindowViewport.current
    var height by remember { mutableFloatStateOf(0f) }
    val width = preferredWidth.coerceAtMost(viewport.width)
    val row = anchor.bounds
    LaunchedEffect(anchor.attached) {
        if (!anchor.attached) session.popups.dismiss(popup)
    }
    val left =
        when {
            row.right + width + 4f <= viewport.width -> row.right + 4f
            row.left - width - 4f >= 0f -> row.left - width - 4f
            else -> (viewport.width - width).coerceAtLeast(0f)
        }
    val top = row.top.coerceIn(0f, (viewport.height - height - 4f).coerceAtLeast(0f))
    val density = LocalDensity.current.density
    val progress = if (popup.animated) remember { Animatable(0f) } else null
    val motion = if (progress != null) {
        val exiting = popup in session.popups.closing
        LaunchedEffect(exiting, height > 0f) {
            if (exiting) {
                progress.animateTo(0f, tween(125))
                session.popups.closing.remove(popup)
            } else if (height > 0f) {
                progress.animateTo(1f, spring(dampingRatio = .78f, stiffness = 420f))
            }
        }
        val pivot = TransformOrigin(
            ((row.center.x - left) / width.coerceAtLeast(1f)).coerceIn(0f, 1f),
            ((row.center.y - top) / height.coerceAtLeast(1f)).coerceIn(0f, 1f),
        )
        val fraction = progress.value
        Modifier.graphicsLayer(
            scaleX = .84f + .16f * fraction,
            scaleY = .84f + .16f * fraction,
            alpha = fraction.coerceIn(0f, 1f),
            transformOrigin = pivot,
            translationX = (row.center.x - left - width / 2).coerceIn(-16f, 16f) * density * (1f - fraction),
        ).then(if (exiting) Modifier.onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) {
            it.changes.forEach { change -> change.consume() }
        } else Modifier)
    } else Modifier
    Box(
        Modifier.offset { IntOffset(left.dp.roundToPx(), top.dp.roundToPx()) }
            .width(width.dp)
            .heightIn(max = (viewport.height - 8f).coerceAtLeast(0f).dp)
            .then(motion)
            .clipToBounds()
            .controlBounds(session, boundsId)
            .onGloballyPositioned {
                height = it.size.height / density
                session.popups.recordBounds(popup, Rect(left, top, left + width, top + height), row)
            }
    ) {
        if (progress == null) content()
        else CompositionLocalProvider(LocalItemReveal provides progress.value.coerceIn(0f, 1f)) { content() }
    }
}

@Composable
fun Modifier.popupHostInput(host: PopupHostState): Modifier {
    val density = LocalDensity.current.density
    return onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
        event.changes.firstOrNull()?.position?.div(density)?.let(host::press)
    }
}

@Composable
fun PopupHost(session: UiSession) {
    (session.popups.entries + session.popups.closing).forEachIndexed { index, popup ->
        key(popup) {
            CompositionLocalProvider(LocalMinecraftItemDepth provides index + 1) {
                Box(Modifier.fillMaxSize()) { with(popup) { Content(session) } }
            }
        }
    }
}
