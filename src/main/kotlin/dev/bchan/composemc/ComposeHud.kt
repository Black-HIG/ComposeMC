package dev.bchan.composemc

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import net.minecraft.client.MinecraftClient
import net.minecraft.util.Identifier
import dev.bchan.composemc.internal.hud.HudManager

/** Non-interactive Compose overlays. All calls are confined to Minecraft's render thread. */
object ComposeHud {
    fun register(
        id: Identifier,
        layer: HudLayer = HudLayer.Last,
        visible: Boolean = true,
        displayWhen: (MinecraftClient) -> Boolean = { true },
        lifetime: HudLifetime = HudLifetime.WorldSession,
        content: @Composable BoxScope.() -> Unit,
    ): HudRegistration = HudManager.register(id, layer, visible, displayWhen, lifetime, content)

    /** Lay out a visible HUD offscreen for the current world. No underlays/overlays are submitted. */
    fun prepare(id: Identifier) = HudManager.prepare(id)

    /** Remove the current registration under this ID. Unknown IDs return false. */
    fun unregister(id: Identifier): Boolean = HudManager.unregister(id)
}
