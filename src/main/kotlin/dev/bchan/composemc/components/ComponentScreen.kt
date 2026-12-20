package dev.bchan.composemc.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import dev.bchan.composemc.MinecraftComposeScreen
import net.minecraft.text.Text

/** A screen with a separate popup stack, focus and input state for each instance. */
abstract class ComponentScreen(title: Text) : MinecraftComposeScreen(title) {
    protected val session = UiSession()
    protected open val theme: ThemeOptions get() = ThemeOptions()

    @Composable
    protected abstract fun BoxScope.Components()

    final override fun onEscapePressed() = session.back()
    override fun onHidden() = session.dispose()

    @Composable
    final override fun Content() {
        ComposeMcTheme(theme) {
            WindowCanvas(
                Modifier.fillMaxSize()
                    .trackPointer(session)
                    .popupHostInput(session.popups)
            ) {
                Components()
                PopupHost(session)
                HoverDescription(session)
            }
        }
    }
}
