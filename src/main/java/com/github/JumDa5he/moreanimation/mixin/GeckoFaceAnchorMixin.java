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
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(GeoReplacedEntityRenderer.class)
public abstract class GeckoFaceAnchorMixin implements GeckoDrawDelegate {
    @Shadow(remap = false)
    protected AnimatableEntity currentAnimatable;

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/AnimatableEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("HEAD"), remap = false)
    private void moreanimation$beginOwned(LivingEntity entity, AnimatableEntity animatable, float yaw, float partial,
                                          PoseStack stack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        InteractionBoneSnapshot.begin(this, entity, animatable);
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
     * 此时 renderLate 已结束，根骨还没有将变换乘进矩阵栈。
     */
    @Override
    public void moreanimation$drawRoot(AnimatedGeoBone bone, PoseStack stack, VertexConsumer buffer, int light,
                                       int overlay, float r, float g, float b, float a) {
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
                moreanimation$drawOriginalBone(bone, stack, buffer, light, overlay, r, g, b, a);
            CollisionModelOverlay.beforeDraw(model);
            return;
        }
        if (bone.geoBone().parent() == null && SackRender.active()
                && SackHeadProfile.gecko(this, currentAnimatable.getCurrentModel(), bone, stack, buffer, light, overlay, r, g, b, a))
            return;
        moreanimation$drawOriginalBone(bone, stack, buffer, light, overlay, r, g, b, a);
    }

    // 只替换本次麻袋绘制所遍历的列表。其他状态保留原始图层调用，允许附属模组独立决定可见性。
    @Redirect(method = "render(Lnet/minecraft/world/entity/LivingEntity;Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/AnimatableEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "FIELD", target = "Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/geo/GeoReplacedEntityRenderer;layerRenderers:Ljava/util/List;"), remap = false)
    private List<GeoLayerRenderer> moreanimation$sackAttachments(GeoReplacedEntityRenderer<?, ?> renderer) {
        if (SackRender.active() && currentAnimatable != null
                && currentAnimatable.getEntity() instanceof EntityMaid maid && SackRender.draws(maid)) return List.of();
        return renderer.getLayerRenderers();
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/AnimatableEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("RETURN"), remap = false)
    private void moreanimation$restore(LivingEntity entity, AnimatableEntity animatable, float yaw, float partial,
                                       PoseStack stack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        var parent = InteractionBoneSnapshot.end(this, entity);
        if (parent != null) currentAnimatable = parent;
        if (!(entity instanceof EntityMaid maid)) return;
        if (!SackRender.hiddenFace()) FaceCakeRenderer.draw(maid, buffers, light);
    }
}
