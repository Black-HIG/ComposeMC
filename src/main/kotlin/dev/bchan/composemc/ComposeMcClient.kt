package dev.bchan.composemc

import net.fabricmc.api.ClientModInitializer

class ComposeMcClient : ClientModInitializer {
    override fun onInitializeClient() = ComposeRuntime.initialize()
}
