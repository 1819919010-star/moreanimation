package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class EffectWorldRenderMixin {
    private static final String DRAW_ENTITY = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V";

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void moreanimation$beginFrame(CallbackInfo ci) {
        EffectRenderContext.beginFrame();
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void moreanimation$endLevel(CallbackInfo ci) {
        EffectRenderContext.endLevel();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = DRAW_ENTITY))
    private void moreanimation$beginMainEntity(CallbackInfo ci) {
        EffectRenderContext.enterMainCall();
    }

    @Inject(method = "renderEntity", at = @At("HEAD"))
    private void moreanimation$captureView(Entity entity, double x, double y, double z, float partial,
                                           PoseStack stack, MultiBufferSource buffers, CallbackInfo ci) {
        EffectRenderContext.enterEntity(entity, x, y, z, stack);
    }

    @Inject(method = "renderEntity", at = @At("RETURN"))
    private void moreanimation$endEntity(CallbackInfo ci) {
        EffectRenderContext.endEntity();
    }
}
