package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.GeckoDrawDelegate;
import com.github.JumDa5he.moreanimation.client.GeckoFaceAnchors;
import com.github.JumDa5he.moreanimation.client.GeckoTailAnchors;
import com.github.JumDa5he.moreanimation.client.InteractionBoneSnapshot;
import com.github.JumDa5he.moreanimation.client.tears.GeckoTearAnchors;
import com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker;
import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeRenderer;
import com.github.JumDa5he.moreanimation.groom.GroomingGeometry;
import com.github.JumDa5he.moreanimation.moodvfx.client.MoodHeadAnchors;
import com.github.JumDa5he.moreanimation.sack.client.SackHeadProfile;
import com.github.JumDa5he.moreanimation.sack.client.SackRender;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketPoseCapture;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.AnimatableEntity;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.GeoLayerRenderer;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.GeoReplacedEntityRenderer;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GeoReplacedEntityRenderer.class)
public abstract class GeckoFaceAnchorMixin implements GeckoDrawDelegate {
    @Shadow(remap = false)
    protected AnimatableEntity<?> currentAnimatable;

    @WrapMethod(method = "render(Lnet/minecraft/world/entity/LivingEntity;Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/AnimatableEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", remap = false)
    private void moreanimation$render(LivingEntity entity, AnimatableEntity<?> animatable, float yaw, float partial,
                                      PoseStack stack, MultiBufferSource buffers, int light, Operation<Void> original) {
        InteractionBoneSnapshot.begin(this, entity, animatable);
        try {
            original.call(entity, animatable, yaw, partial, stack, buffers, light);
        } finally {
            var parent = InteractionBoneSnapshot.end(this, entity);
            if (parent != null) currentAnimatable = parent;
        }
        if (entity instanceof EntityMaid maid && !SackRender.hiddenFace()) FaceCakeRenderer.draw(maid, buffers, light);
    }

    @Inject(method = "renderEarly(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;FLnet/minecraft/client/renderer/MultiBufferSource;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V", at = @At("RETURN"), remap = false)
    private void moreanimation$prepare(LivingEntity entity, PoseStack stack, float partial, MultiBufferSource buffers,
                                       VertexConsumer buffer, int light, int overlay, float r, float g, float b,
                                       float a, CallbackInfo ci) {
        if (entity instanceof EntityMaid maid) {
            InteractionBoneSnapshot.prepare(this, maid, stack, partial, buffers);
        }
    }

    /**
     * 在 renderLate 之后、根骨变换之前采样，保留其他模组对递归绘制的接管。
     */
    @Override
    public void moreanimation$drawRoot(AnimatedGeoBone bone, PoseStack stack, VertexConsumer buffer, int light,
                                      int overlay, float r, float g, float b, float a, Operation<Void> original) {
        var pending = bone.geoBone().parent() == null ? InteractionBoneSnapshot.takeRoot(this) : null;
        if (pending != null) {
            var maid = pending.maid();
            var model = pending.model();
            var texture = pending.texture();
            var buffers = pending.buffers();
            SackRender.bodyModel(maid, model);
            CollisionModelOverlay.gecko(maid, model, pending.partial(), stack);
            GroomingGeometry.captureFinal(model);
            BoneHitPicker.gecko(maid, model, stack, pending.partial());
            pending.pinTail();
            GeckoFaceAnchors.capture(maid.getId(), model, stack);
            if (!SackRender.hiddenFace()) GeckoTearAnchors.capture(maid, model, texture, stack, buffers, light);
            GeckoTailAnchors.capture(maid.getId(), model, texture, stack);
            BlanketPoseCapture.gecko(maid, model, stack, buffers);
            MoodHeadAnchors.gecko(maid, model, stack, buffers);
            if (!SackHeadProfile.gecko(this, model, bone, stack, buffer, light, overlay, r, g, b, a))
                original.call(this, bone, stack, buffer, light, overlay, r, g, b, a);
            CollisionModelOverlay.beforeDraw(model);
            return;
        }
        if (bone.geoBone().parent() == null && SackRender.active()
                && SackHeadProfile.gecko(this, currentAnimatable.getCurrentModel(), bone, stack, buffer, light, overlay, r, g, b, a))
            return;
        original.call(this, bone, stack, buffer, light, overlay, r, g, b, a);
    }

    @WrapOperation(method = "render(Lnet/minecraft/world/entity/LivingEntity;Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/AnimatableEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/geo/GeoLayerRenderer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"), remap = false)
    private void moreanimation$sackAttachments(GeoLayerRenderer<?, ?> layer, PoseStack stack, MultiBufferSource buffers, int light,
                                               Entity entity, float swing, float amount, float partial, float age, float yaw,
                                               float pitch, Operation<Void> original) {
        if (!(entity instanceof EntityMaid maid) || !SackRender.draws(maid))
            original.call(layer, stack, buffers, light, entity, swing, amount, partial, age, yaw, pitch);
    }
}
