package dev.bchan.composemc

import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.MinecraftClient

/**
 * Owns one reusable screen and its composition. Hidden screens receive no rendering or
 * observed-data sampling. Close the registration to release it; client shutdown also releases all
 * registrations. Screen-local editing and popups belong in MinecraftComposeScreen.onHidden.
 */
class PreparedScreen<S : MinecraftComposeScreen>
internal constructor(private val factory: () -> S) : AutoCloseable {
    private var screen: S? = null
    private var closed = false
    internal var prepared = false
        private set

    internal fun prepare(client: MinecraftClient) {
        RenderSystem.assertOnRenderThread()
        if (closed || prepared) return
        val value = screen()
        // An early opening may already have built the scene. Never preload an active screen.
        if (client.currentScreen !== value) {
            try {
                value.preload(client)
            } catch (failure: Throwable) {
                close()
                throw failure
            }
        }
        prepared = true
    }

    /** A title-screen preload may have used a different GUI scale or framebuffer size. */
    fun refreshForWindow() {
        RenderSystem.assertOnRenderThread()
        val client = MinecraftClient.getInstance()
        val value = screen ?: return
        if (closed || !prepared || client.currentScreen === value) return
        if (!value.matchesWindow(client)) value.preload(client)
    }

    internal fun preloadStep(): Boolean = prepared && !closed && screen?.preloadStep() == true

    fun open() {
        RenderSystem.assertOnRenderThread()
        check(!closed) { "Prepared screen is closed" }
        val client = MinecraftClient.getInstance()
        val value = screen()
        if (client.currentScreen !== value) client.setScreen(value)
    }

    private fun screen(): S =
        screen
            ?: factory().also {
                it.retainComposition = true
                screen = it
            }

    override fun close() {
        RenderSystem.assertOnRenderThread()
        if (closed) return
        closed = true
        screen?.let {
            val client = MinecraftClient.getInstance()
            if (client.currentScreen === it) client.setScreen(null)
            it.releaseComposition()
        }
        screen = null
        ComposeRuntime.removePreparedScreen(this)
    }
}
