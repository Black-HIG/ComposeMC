package dev.bchan.composemc.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.bchan.composemc.ComposeRuntime;

/** Compose HUD insertion and deferred texture retirement around GUI submission. */
@Mixin(GameRenderer.class)
public abstract class MixinComposeGui {
    @Inject(method = "render", at = @At("HEAD"))
    private void composemc$composeBegin(RenderTickCounter ticks, boolean tick, CallbackInfo ci) {
        ComposeRuntime.beginFrame();
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/MinecraftClient;getOverlay()Lnet/minecraft/client/gui/screen/Overlay;", ordinal = 0))
    private void composemc$composeBeforeScreens(RenderTickCounter ticks, boolean tick, CallbackInfo ci,
                                               @Local DrawContext context) {
        ComposeRuntime.beforeScreens(context);
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"))
    private void composemc$composeAfterScreens(RenderTickCounter ticks, boolean tick, CallbackInfo ci,
                                              @Local DrawContext context) {
        ComposeRuntime.afterScreens(context);
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V",
            shift = At.Shift.AFTER))
    private void composemc$composeSubmitted(RenderTickCounter ticks, boolean tick, CallbackInfo ci) {
        ComposeRuntime.submitted();
    }
}
