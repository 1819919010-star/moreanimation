package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeAnchors;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeRenderer;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketPoseCapture;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.github.tartaricacid.touhoulittlemaid.client.renderer.entity.EntityMaidRenderer;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class CollisionBedrockMixin {
    @Shadow
    protected EntityModel<?> model;

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private void moreanimation$applyCollision(LivingEntity entity, float yaw, float partial, PoseStack stack,
                                              MultiBufferSource buffers, int light, CallbackInfo ci) {
        if ((Object) this instanceof EntityMaidRenderer && entity instanceof EntityMaid maid && model instanceof BedrockModel<?> bedrock) {
            com.github.JumDa5he.moreanimation.sack.client.SackRender.bodyModel(maid, bedrock);
            CollisionModelOverlay.bedrock(maid, bedrock, partial, stack);
            com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker.bedrock(maid, bedrock, stack, partial);
            BlanketPoseCapture.bedrock(maid, bedrock, stack, buffers);
            FaceCakeAnchors.bedrock(maid, bedrock, stack, buffers, light);
        }
    }

    @WrapOperation(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"))
    private void moreanimation$sackAttachments(net.minecraft.client.renderer.entity.layers.RenderLayer<?, ?> layer, PoseStack stack, MultiBufferSource buffers, int light,
                                               net.minecraft.world.entity.Entity entity, float swing, float amount, float partial, float age, float yaw, float pitch,
                                               Operation<Void> original) {
        if (!(entity instanceof EntityMaid maid) || !com.github.JumDa5he.moreanimation.sack.client.SackRender.draws(maid))
            original.call(layer, stack, buffers, light, entity, swing, amount, partial, age, yaw, pitch);
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("RETURN"))
    private void moreanimation$restoreCollision(LivingEntity entity, float yaw, float partial, PoseStack stack,
                                                MultiBufferSource buffers, int light, CallbackInfo ci) {
        if ((Object) this instanceof EntityMaidRenderer && entity instanceof EntityMaid maid && model instanceof BedrockModel<?> bedrock) {
            CollisionModelOverlay.restore(bedrock);
            if (!com.github.JumDa5he.moreanimation.sack.client.SackRender.hiddenFace())
                FaceCakeRenderer.draw(maid, buffers, light);
        }
    }
}
