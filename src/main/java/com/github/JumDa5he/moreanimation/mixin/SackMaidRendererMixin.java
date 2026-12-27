package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;

import com.github.JumDa5he.moreanimation.sack.client.SackRender;
import com.github.tartaricacid.touhoulittlemaid.client.renderer.entity.EntityMaidRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityMaidRenderer.class)
public abstract class SackMaidRendererMixin {
    @Inject(method="render(Lnet/minecraft/world/entity/Mob;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",at=@At("HEAD"))
    private void moreanimation$enterSack(Mob entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light,CallbackInfo ci) {
        SackRender.begin(entity,stack);
    }
    // 此处在气泡之后、三种模型分流之前。头、泪痕和袋壳共用姿态，气泡仍面向观察者。
    @Inject(method="render(Lnet/minecraft/world/entity/Mob;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At(value="INVOKE",target="Lcom/github/tartaricacid/touhoulittlemaid/api/entity/IMaid;isYsmModel()Z",remap=false))
    private void moreanimation$applySackPose(Mob entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light,CallbackInfo ci) {
        SackRender.applyPose(entity,partial,stack);
    }
    @Inject(method="render(Lnet/minecraft/world/entity/Mob;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",at=@At("RETURN"))
    private void moreanimation$finishSack(Mob entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light,CallbackInfo ci) {
        SackRender.finish(entity,partial,stack,buffers,light);
        if (entity instanceof com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid maid
                && EffectRenderContext.accepts(maid, buffers)) {
            PoseStack world = EffectRenderContext.worldStack();
            com.github.JumDa5he.moreanimation.client.retch.RetchClient.drawAttached(maid, world, buffers, partial);
            com.github.JumDa5he.moreanimation.client.tears.LocalTears.drawAttached(maid, world, buffers, partial);
            com.github.JumDa5he.moreanimation.moodvfx.client.MoodVisualClient.drawAttached(maid, world, buffers, partial);
        }
    }
}
