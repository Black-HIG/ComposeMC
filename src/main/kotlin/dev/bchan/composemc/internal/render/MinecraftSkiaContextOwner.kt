package dev.bchan.composemc.internal.render

import dev.bchan.composemc.graphics.GlStateScope
import com.mojang.blaze3d.systems.RenderSystem
import org.jetbrains.skia.DirectContext

/** Owns the single Skia context associated with Minecraft's current live GL context. */
internal object MinecraftSkiaContextOwner {

    private var context: DirectContext? = null
    private var generation = 0
    private var shutdown = false

    /** A non-owning, generation-checked view. Borrowers cannot close the shared context. */
    internal class BorrowedContext internal constructor(private val generation: Int) {
        fun get(): DirectContext = resolve(generation)

        val identity: Int
            get() = System.identityHashCode(get())
    }

    fun borrow(): BorrowedContext {
        RenderSystem.assertOnRenderThread()
        check(!shutdown) { "Minecraft Skia context owner is shut down" }
        if (context == null) {
            val state = GlStateScope.State.capture()
            try {
                context =
                    checkNotNull(DirectContext.makeGL()) {
                        "Skia could not create a GL DirectContext"
                    }
                generation++
            } finally {
                state.restore()
            }
        }
        return BorrowedContext(generation)
    }

    private fun resolve(expectedGeneration: Int): DirectContext {
        RenderSystem.assertOnRenderThread()
        check(!shutdown && generation == expectedGeneration) { "Borrowed Skia context is stale" }
        return checkNotNull(context) { "Borrowed Skia context is no longer alive" }
    }

    fun close() {
        RenderSystem.assertOnRenderThread()
        if (shutdown) return
        shutdown = true
        context?.let {
            it.close()
        }
        context = null
    }
}
