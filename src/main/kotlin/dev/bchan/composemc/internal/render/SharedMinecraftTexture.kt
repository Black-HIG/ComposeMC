package dev.bchan.composemc.internal.render

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import com.mojang.blaze3d.textures.GpuTexture
import com.mojang.blaze3d.textures.TextureFormat
import java.util.OptionalDouble
import net.minecraft.client.texture.AbstractTexture
import net.minecraft.client.texture.GlTexture

/** A Minecraft-owned RGBA texture which Skia targets through a private OpenGL FBO. */
internal class SharedMinecraftTexture(width: Int, height: Int) : AbstractTexture() {
    init {
        RenderSystem.assertOnRenderThread()
        glTexture =
            RenderSystem.getDevice()
                .createTexture(
                    "Compose offscreen texture",
                    GpuTexture.USAGE_TEXTURE_BINDING or GpuTexture.USAGE_RENDER_ATTACHMENT,
                    TextureFormat.RGBA8,
                    width,
                    height,
                    1,
                    1,
                )
        glTextureView = RenderSystem.getDevice().createTextureView(glTexture)
        sampler =
            RenderSystem.getDevice()
                .createSampler(
                    AddressMode.CLAMP_TO_EDGE,
                    AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR,
                    FilterMode.LINEAR,
                    1,
                    OptionalDouble.empty(),
                )
    }

    val glId: Int
        get() = (glTexture as GlTexture).glId
}
