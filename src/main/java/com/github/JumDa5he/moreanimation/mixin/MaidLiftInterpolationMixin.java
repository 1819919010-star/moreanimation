package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.ActivePushPullInput;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 承重转向时服务端逐刻发送位置。持有者只插值到下一刻，旁观、传送和普通行走沿用原逻辑。 */
@Mixin(LivingEntity.class)
abstract class MaidLiftInterpolationMixin {
    @Shadow protected int lerpSteps;

    @Inject(method = "lerpTo(DDDFFIZ)V", at = @At("RETURN"), require = 1)
    private void moreanimation$followLift(double x, double y, double z, float yaw, float pitch,
                                          int steps, boolean teleport, CallbackInfo ci) {
        if (teleport || steps != 3 || !((Object)this instanceof EntityMaid maid) || !maid.level().isClientSide) return;
        var frame = ActivePushPullInput.debugFrame();
        if (frame == null || frame.ended() || !frame.traction().carrying() || frame.targetId() != maid.getId()
                || !frame.target().equals(maid.getUUID())) return;
        double distance = maid.distanceToSqr(x, y, z);
        if (distance > .0009 && distance < 4) lerpSteps = distance < 1.60 ? 1 : 2;
    }
}
