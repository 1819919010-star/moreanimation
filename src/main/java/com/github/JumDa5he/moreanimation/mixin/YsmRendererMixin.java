package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.ysm.YsmAnimationBridge;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmFaceAnchors;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmRenderPass;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static com.github.JumDa5he.moreanimation.compat.ysm.YsmSignatures.*;

@Pseudo
@Mixin(targets = RENDERER, remap = false)
public abstract class YsmRendererMixin {
    @Inject(method = RENDER_METHOD,
            at = @At(value = "INVOKE", target = CALCULATE_POSE))
    private void moreanimation$restore(@Coerce Object animatable, ResourceLocation texture,
                                       float entityYaw, float partialTick, PoseStack poseStack,
                                       MultiBufferSource buffer, int packedLight, CallbackInfo ci) {
        YsmRenderPass.begin(animatable);
    }

    @Inject(method = RENDER_METHOD,
            at = @At(value = "INVOKE", target = CALCULATE_POSE, shift = At.Shift.AFTER))
    private void moreanimation$apply(@Coerce Object animatable, ResourceLocation texture,
                                     float entityYaw, float partialTick, PoseStack poseStack,
                                     MultiBufferSource buffer, int packedLight, CallbackInfo ci) {
        com.github.JumDa5he.moreanimation.compat.ysm.YsmLeanGaze.restore(animatable);
        YsmAnimationBridge.after(animatable, partialTick);
    }

    @Inject(method = RENDER_METHOD, at = @At(value = "INVOKE", target = DRAW_MODEL))
    private void moreanimation$interactionPose(@Coerce Object animatable, ResourceLocation texture,
                                               float yaw, float partialTick, PoseStack stack,
                                               MultiBufferSource buffers, int light, CallbackInfo ci) {
        // 此时 1.21 渲染器已经完成实体朝向与模型缩放，坐标可用于骨骼定位。
        YsmAnimationBridge.applyOwned(animatable);
        com.github.JumDa5he.moreanimation.groom.GroomingYsm.apply(animatable, stack);
        YsmAnimationBridge.applyCollision(animatable, partialTick, stack);
        com.github.JumDa5he.moreanimation.groom.GroomingYsm.captureFinal(animatable);
        com.github.JumDa5he.moreanimation.compat.ysm.YsmStandingHandPose.apply(animatable, stack, partialTick);
        com.github.JumDa5he.moreanimation.compat.ysm.YsmStepLeg.apply(animatable, stack, partialTick);
        YsmAnimationBridge.captureHitProxies(animatable, stack, partialTick);
        YsmAnimationBridge.sampleSack(animatable, stack);
        if (!com.github.JumDa5he.moreanimation.sack.client.SackRender.hiddenFace())
            com.github.JumDa5he.moreanimation.compat.ysm.YsmTearAnchors.capture(animatable, texture, stack, buffers, light);
        com.github.JumDa5he.moreanimation.compat.ysm.YsmTailAnchors.capture(animatable, texture, stack);
        YsmFaceAnchors.capture(animatable, stack);
        com.github.JumDa5he.moreanimation.sleepblanket.YsmBlanketPoseCapture.capture(animatable, stack, buffers);
        com.github.JumDa5he.moreanimation.moodvfx.client.MoodHeadAnchors.ysm(animatable, stack, buffers);
    }

    @Inject(method = RENDER_METHOD, at = @At(value = "INVOKE", target = DRAW_MODEL,
            shift = At.Shift.AFTER))
    private void moreanimation$finishBlanket(@Coerce Object animatable, ResourceLocation texture,
                                             float yaw, float partialTick, PoseStack stack,
                                             MultiBufferSource buffers, int light, CallbackInfo ci) {
        com.github.JumDa5he.moreanimation.collision.client.SackYsmMask.finish();
        com.github.JumDa5he.moreanimation.sleepblanket.YsmBlanketVertexSampler.finish(animatable);
    }

    @Inject(method = RENDER_METHOD, at = @At("RETURN"))
    private void moreanimation$finishPose(@Coerce Object animatable, ResourceLocation texture,
                                          float yaw, float partialTick, PoseStack stack,
                                          MultiBufferSource buffers, int light, CallbackInfo ci) {
        YsmRenderPass.finish(animatable);
        if (!com.github.JumDa5he.moreanimation.sack.client.SackRender.hiddenFace())
            com.github.JumDa5he.moreanimation.compat.ysm.YsmTearAnchors.drawAttachment(animatable, buffers, light);
    }
}
