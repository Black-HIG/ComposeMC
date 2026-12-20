@file:OptIn(
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.ui.InternalComposeUiApi::class,
)

package dev.bchan.composemc.internal.hud

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.mojang.blaze3d.systems.RenderSystem
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.util.Identifier
import dev.bchan.composemc.HudLayer
import dev.bchan.composemc.HudLifetime
import dev.bchan.composemc.HudRegistration
import dev.bchan.composemc.internal.render.ComposeHostBounds
import dev.bchan.composemc.internal.render.ComposeSceneHost

/** Registration definitions are independent of world sessions and running scenes. */
internal object HudManager {
    private val registrations = linkedMapOf<Identifier, Entry>()
    // Fabric 0.141.x keeps removed IDs as tombstones. A stable forwarding slot permits reuse
    // without retaining content/scene closures. A reused ID must keep its original position.
    private val slots = mutableMapOf<Identifier, HudLayer>()
    private val beforeScreen = mutableListOf<Identifier>()
    private val afterScreen = mutableListOf<Identifier>()
    private var worldIdentity: Any? = null
    private var initialized = false
    private var stopped = false
    private var rendering = false

    fun register(
        id: Identifier,
        layer: HudLayer,
        visible: Boolean,
        displayWhen: (MinecraftClient) -> Boolean,
        lifetime: HudLifetime,
        content: @Composable BoxScope.() -> Unit,
    ): HudRegistration {
        assertMutationAllowed()
        check(!stopped) { "ComposeMC HUD manager has stopped" }
        require(id !in registrations) { "HUD $id is already registered" }
        val previous = slots[id]
        require(previous == null || previous == layer) {
            "HUD $id must reuse its original rendering position $previous; use a new ID to change position"
        }
        if (previous == null) installSlot(id, layer)
        val entry = Entry(id, layer, visible, displayWhen, lifetime, content)
        registrations[id] = entry
        return entry
    }

    private fun installSlot(id: Identifier, layer: HudLayer) {
        val callback = HudElement { context, _ -> renderOne(id, context, gameHud = true) }
        when (layer) {
            HudLayer.First -> HudElementRegistry.addFirst(id, callback)
            HudLayer.Last -> HudElementRegistry.addLast(id, callback)
            HudLayer.BeforeScreen -> beforeScreen += id
            HudLayer.AfterScreen -> afterScreen += id
            is HudLayer.Before -> installRelative(id, layer.element, before = true, callback)
            is HudLayer.After -> installRelative(id, layer.element, before = false, callback)
        }
        slots[id] = layer
    }

    private fun installRelative(
        id: Identifier,
        reference: Identifier,
        before: Boolean,
        callback: HudElement,
    ) {
        val known = slots[reference]
        if (known != null)
            require(reference in registrations) { "Reference HUD $reference is not registered" }
        val list =
            when {
                reference in beforeScreen -> beforeScreen
                reference in afterScreen -> afterScreen
                else -> null
            }
        if (list != null) {
            val index = list.indexOf(reference)
            list.add(index + if (before) 0 else 1, id)
        } else if (before) HudElementRegistry.attachElementBefore(reference, id, callback)
        else HudElementRegistry.attachElementAfter(reference, id, callback)
    }

    fun unregister(id: Identifier): Boolean {
        assertMutationAllowed()
        val entry = registrations[id] ?: return false
        entry.unregister()
        return true
    }

    /** Called at frame start as well as ticks, even when no in-game HUD callback runs. */
    fun synchronizeWorld(client: MinecraftClient) {
        RenderSystem.assertOnRenderThread()
        if (!initialized) {
            initialized = true
            worldIdentity = client.world
            return
        }
        if (worldIdentity !== client.world) {
            worldIdentity = client.world
            registrations.values
                .toList()
                .filter { it.lifetime == HudLifetime.WorldSession }
                .forEach { it.resetScene() }
        }
    }

    @JvmStatic fun beforeScreens(context: DrawContext) = renderGroup(beforeScreen, context)

    @JvmStatic fun afterScreens(context: DrawContext) = renderGroup(afterScreen, context)

    private fun renderGroup(ids: List<Identifier>, context: DrawContext) {
        ids.toList().forEach { renderOne(it, context, gameHud = false) }
    }

    /** Prepare the actual world-session host without emitting GUI commands or live overlays. */
    fun prepare(id: Identifier) {
        assertMutationAllowed()
        renderOne(id, context = null, gameHud = true)
    }

    private fun renderOne(id: Identifier, context: DrawContext?, gameHud: Boolean) {
        val client = MinecraftClient.getInstance()
        synchronizeWorld(client)
        val entry = registrations[id] ?: return
        if (!entry.isVisible || (gameHud && client.options.hudHidden)) return
        rendering = true
        try {
            if (!checkNotNull(entry.displayWhen)(client)) return
            if (context == null && entry.host != null) return
            val host =
                entry.host
                    ?: ComposeSceneHost({ client }) {
                            Box(Modifier.fillMaxSize()) { checkNotNull(entry.content).invoke(this) }
                        }
                        .also { entry.host = it }
            host.ensure(
                ComposeHostBounds(0, 0, context?.scaledWindowWidth ?: client.window.scaledWidth,
                    context?.scaledWindowHeight ?: client.window.scaledHeight)
            )
            if (context == null) {
                host.target?.render()
                return
            }
            // GUI extraction can batch/reorder overlapping primitives; root boundaries preserve
            // HUD/Screen insertion order, including independently registered Compose textures.
            context.createNewRootLayer()
            host.draw(context)
            context.createNewRootLayer()
        } finally {
            rendering = false
        }
    }

    fun shutdown() {
        assertMutationAllowed()
        stopped = true
        registrations.values.toList().forEach { it.unregister() }
    }

    private fun assertMutationAllowed() {
        RenderSystem.assertOnRenderThread()
        check(!rendering) {
            "Do not change HUD registration/visibility inside content, displayWhen or render callbacks"
        }
    }

    private class Entry(
        override val id: Identifier,
        val layer: HudLayer,
        visible: Boolean,
        var displayWhen: ((MinecraftClient) -> Boolean)?,
        val lifetime: HudLifetime,
        var content: (@Composable BoxScope.() -> Unit)?,
    ) : HudRegistration {
        var host: ComposeSceneHost? = null
        override var isRegistered by mutableStateOf(true)
            private set

        private var visibility by mutableStateOf(visible)
        override var isVisible: Boolean
            get() = visibility
            set(value) {
                assertMutationAllowed()
                check(isRegistered) { "HUD $id is unregistered" }
                visibility = value
            }

        fun resetScene() {
            host?.close()
            host = null
        }

        override fun unregister() {
            assertMutationAllowed()
            if (!isRegistered) return
            isRegistered = false
            if (registrations[id] === this) registrations.remove(id)
            resetScene()
            content = null
            displayWhen = null
        }
    }
}
