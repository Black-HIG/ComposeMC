package dev.bchan.composemc

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import dev.bchan.composemc.internal.hud.HudManager
import dev.bchan.composemc.internal.platform.SkiaNativeRuntime
import dev.bchan.composemc.internal.render.ComposeResourceRetirement
import dev.bchan.composemc.graphics.GpuWarmup
import dev.bchan.composemc.internal.render.ComposeWarmup
import dev.bchan.composemc.internal.render.MinecraftSkiaContextOwner

/** Lifecycle and GUI submission bridge used by ComposeMC and its rendering mixin. */
object ComposeRuntime {
    private var initialized = false
    private val screenPreloads = mutableListOf<() -> MinecraftComposeScreen>()
    private val preparedScreens = mutableSetOf<PreparedScreen<*>>()

    /** Prepare and retain one screen for repeated opening, with explicit lifetime ownership. */
    fun <S : MinecraftComposeScreen> prepareScreen(factory: () -> S): PreparedScreen<S> =
        PreparedScreen(factory).also { preparedScreens += it }

    internal fun removePreparedScreen(screen: PreparedScreen<*>) {
        preparedScreens -= screen
    }

    /**
     * Warm a screen's widgets, fonts and input paths after resource loading, without displaying it.
     */
    fun preloadScreen(factory: () -> MinecraftComposeScreen) {
        screenPreloads += factory
    }

    @JvmStatic
    fun initialize() {
        if (initialized) return
        SkiaNativeRuntime.initialize()
        initialized = true
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            HudManager.synchronizeWorld(client)
            if (client.overlay == null) {
                val warmed = ComposeWarmup.run(client)
                val pending = screenPreloads.toList()
                screenPreloads.clear()
                pending.forEach { factory -> factory().preload(client) }
                val unprepared = preparedScreens.filter { !it.prepared }
                unprepared.forEach { it.prepare(client) }
                // GPU programs compile one per otherwise idle tick, never stacked on the work above.
                if (!warmed && pending.isEmpty() && unprepared.isEmpty()) {
                    val loading = client.world == null ||
                        client.currentScreen is net.minecraft.client.gui.screen.world.LevelLoadingScreen
                    if (!loading || preparedScreens.none { it.preloadStep() }) GpuWarmup.tick()
                }
            }
        }
        ClientLifecycleEvents.CLIENT_STOPPING.register { client ->
            if (client.currentScreen is MinecraftComposeScreen) client.setScreen(null)
            preparedScreens.toList().forEach(PreparedScreen<*>::close)
            HudManager.shutdown()
            ComposeResourceRetirement.submitted()
            MinecraftSkiaContextOwner.close()
        }
    }

    var frameId = 0L
        private set

    @JvmStatic fun beginFrame() {
        frameId++
        HudManager.synchronizeWorld(MinecraftClient.getInstance())
    }

    @JvmStatic fun beforeScreens(context: DrawContext) = HudManager.beforeScreens(context)

    @JvmStatic fun afterScreens(context: DrawContext) = HudManager.afterScreens(context)

    @JvmStatic fun submitted() = ComposeResourceRetirement.submitted()
}
