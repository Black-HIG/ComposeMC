package dev.bchan.composemc

import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.KeyEvent
import java.awt.Component
import java.awt.event.KeyEvent as AwtKeyEvent

/** Original GLFW code for Minecraft bindings, including left/right modifier keys. */
val KeyEvent.minecraftKeyCode: Int?
    get() = (awtEventOrNull as? MinecraftAwtKeyEvent)?.minecraftCode

internal class MinecraftAwtKeyEvent(
    source: Component,
    id: Int,
    whenMillis: Long,
    modifiers: Int,
    code: Int,
    character: Char,
    location: Int,
    val minecraftCode: Int?,
) : AwtKeyEvent(source, id, whenMillis, modifiers, code, character, location)
