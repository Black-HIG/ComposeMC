package dev.bchan.composemc.internal.render

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import net.minecraft.client.MinecraftClient

/** Keep effects and resumed coroutines on the same thread as scene input, layout and drawing. */
internal class MinecraftCoroutineDispatcher(private val client: MinecraftClient) :
    CoroutineDispatcher() {
    // Effects can resume during subcomposition/layout. Queue even on the render thread
    // so a scrolling effect cannot start another measure before that pass finishes.
    override fun isDispatchNeeded(context: CoroutineContext): Boolean = true

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        client.send(block)
    }
}
