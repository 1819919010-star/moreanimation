package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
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
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void moreanimation$beginFrame(CallbackInfo ci) {
        EffectRenderContext.beginFrame();
    }

    // 限定原版世界的实体调用。Iris 另行调用 renderEntity 绘制阴影时不发布拾取和特效。
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private void moreanimation$worldEntity(LevelRenderer renderer, Entity entity, double x, double y, double z, float partial,
                                           PoseStack stack, MultiBufferSource buffers, Operation<Void> original) {
        EffectRenderContext.worldEntity(entity, x, y, z, buffers, stack,
                () -> original.call(renderer, entity, x, y, z, partial, stack, buffers));
    }
}
