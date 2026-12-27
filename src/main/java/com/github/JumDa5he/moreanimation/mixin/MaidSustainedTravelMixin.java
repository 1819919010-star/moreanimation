package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.collision.LiftSeat;
import com.github.JumDa5he.moreanimation.collision.SprintStagger;
import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 将地面推拉和悬空牵引都并入女仆本来的那一次碰撞移动。
 */
@Mixin(EntityMaid.class)
public abstract class MaidSustainedTravelMixin {
    @Inject(method = "setInSittingPose(Z)V", at = @At("RETURN"))
    private void moreanimation$seatChanged(boolean sitting, CallbackInfo ci) {
        LiftSeat.seatChanged((EntityMaid) (Object) this);
    }

    @ModifyArg(method = "handleRelativeFrictionAndCalculateMovement", at = @At(value = "INVOKE",
            target = "Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"),
            index = 1, require = 1)
    private Vec3 moreanimation$forceTravel(Vec3 original) {
        EntityMaid maid = (EntityMaid) (Object) this;
        return SprintStagger.travel(maid, SustainedForceSessions.travel(maid, original));
    }

    @Inject(method = "handleRelativeFrictionAndCalculateMovement", at = @At("RETURN"), require = 1)
    private void moreanimation$forceTravelResult(Vec3 input, float friction, CallbackInfoReturnable<Vec3> result) {
        SustainedForceSessions.afterTravel((EntityMaid) (Object) this);
    }
}
