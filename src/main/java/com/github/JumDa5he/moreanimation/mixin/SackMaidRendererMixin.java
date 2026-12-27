package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sack.client.SackRender;
import com.github.tartaricacid.touhoulittlemaid.client.renderer.entity.EntityMaidRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityMaidRenderer.class)
public abstract class SackMaidRendererMixin {
    // 伪装或蛋糕状态可能在模型分流前取消渲染。越过该检查再进入麻袋姿态，提前返回也不会遗留栈帧。
    @Inject(method="render(Lnet/minecraft/world/entity/Mob;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At(value="INVOKE",target="Lcom/github/tartaricacid/touhoulittlemaid/api/entity/IMaid;isYsmModel()Z",remap=false,shift=At.Shift.AFTER))
    private void moreanimation$enterSack(Mob entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light,CallbackInfo ci) {
        SackRender.begin(entity,stack);
        SackRender.applyPose(entity,partial,stack);
    }

    @Inject(method="render(Lnet/minecraft/world/entity/Mob;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            slice=@Slice(from=@At(value="INVOKE",target="Lcom/github/tartaricacid/touhoulittlemaid/api/entity/IMaid;isYsmModel()Z",remap=false)),
            at=@At("RETURN"))
    private void moreanimation$finishSack(Mob entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light,CallbackInfo ci) {
        SackRender.finish(entity,partial,stack,buffers,light);
        if (entity instanceof com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid maid
                && com.github.JumDa5he.moreanimation.client.render.EffectRenderContext.accepts(maid,buffers)) {
            com.github.JumDa5he.moreanimation.moodvfx.client.MoodVisualClient.drawAttached(maid,partial,stack,buffers,light);
            com.github.JumDa5he.moreanimation.client.tears.LocalTears.drawAttached(maid,partial,stack,buffers,light);
            com.github.JumDa5he.moreanimation.client.retch.RetchClient.drawAttached(maid,partial,stack,buffers,light);
        }
    }
}
