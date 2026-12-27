package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.PlayerArmPass;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class StandingHandPlayerMixin {
    @Shadow
    protected EntityModel<?> model;

    @WrapMethod(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V")
    private void moreanimation$arms(LivingEntity entity, float yaw, float partial, PoseStack stack,
                                    MultiBufferSource buffers, int light, Operation<Void> original) {
        if (!(entity instanceof AbstractClientPlayer player) || !(model instanceof PlayerModel<?> skin)) {
            original.call(entity, yaw, partial, stack, buffers, light);
            return;
        }
        PlayerArmPass.begin(player, skin);
        try {
            original.call(entity, yaw, partial, stack, buffers, light);
        } finally {
            PlayerArmPass.finish(player);
        }
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private void moreanimation$prepareArms(LivingEntity entity, float yaw, float partial, PoseStack stack,
                                           MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (entity instanceof AbstractClientPlayer player) PlayerArmPass.hide(player, stack, partial);
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V", shift = At.Shift.AFTER))
    private void moreanimation$renderArms(LivingEntity entity, float yaw, float partial, PoseStack stack,
                                          MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (entity instanceof AbstractClientPlayer player) PlayerArmPass.render(player, stack, buffers, light);
    }

}
