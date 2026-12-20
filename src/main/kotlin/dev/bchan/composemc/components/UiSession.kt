package dev.bchan.composemc.components

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

/** Screen-local popup stack, bounds and hover state. */
class UiSession {
    val popups = PopupHostState()
    var description by mutableStateOf("")
        private set

    private var descriptionOwner: Any? = null
    var pointerPosition by mutableStateOf(Offset.Zero)
    private val bounds = mutableMapOf<String, Rect>()
    val controlBounds: Map<String, Rect>
        get() = bounds

    internal fun recordBounds(id: String, rect: Rect) {
        bounds[id] = rect
    }

    internal fun showDescription(owner: Any, text: String) {
        descriptionOwner = owner
        description = text
    }

    internal fun hideDescription(owner: Any) {
        if (descriptionOwner === owner) {
            descriptionOwner = null
            description = ""
        }
    }

    fun back(): Boolean = popups.back()

    fun dispose() {
        popups.clear()
        descriptionOwner = null
        description = ""
        bounds.clear()
    }
}
