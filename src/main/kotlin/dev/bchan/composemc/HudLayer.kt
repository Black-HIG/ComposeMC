package dev.bchan.composemc

import net.minecraft.util.Identifier

/** Rendering position, independent of Compose layout and display conditions. */
sealed interface HudLayer {
    /** First/last refer to the in-game HUD sequence, not to the entire GUI. */
    data object First : HudLayer

    data object Last : HudLayer

    data class Before(val element: Identifier) : HudLayer

    data class After(val element: Identifier) : HudLayer

    /** After the game HUD, before the active Screen or loading Overlay. */
    data object BeforeScreen : HudLayer

    /** After Screen/Overlay and remaining vanilla GUI extraction, even without a world. */
    data object AfterScreen : HudLayer

    companion object {
        fun before(element: Identifier): HudLayer = Before(element)

        fun after(element: Identifier): HudLayer = After(element)
    }
}

/** Controls scene resets; it does not restrict where or when content is drawn. */
enum class HudLifetime {
    /** Recreate the scene whenever the client world identity changes, including to/from null. */
    WorldSession,
    /** Retain the scene until this registration is explicitly removed or the client stops. */
    Registration,
}

interface HudRegistration : AutoCloseable {
    val id: Identifier
    val isRegistered: Boolean
    /** Requested visibility; temporary render conditions never overwrite it. */
    var isVisible: Boolean

    fun unregister()

    override fun close() = unregister()
}
