package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import com.github.JumDa5he.moreanimation.compat.event.HeartCircle;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackMobility;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.LivingEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityMaid.class, remap = false)
public abstract class StandingHandAiMixin {
    // 仅扩展本次 AI 步进的暂停条件。保留原始界面标记和其他附属对 Brain.tick 的注入。
    @Redirect(method = "customServerAiStep", remap = true, require = 1, allow = 1,
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, remap = false,
                    target = "Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;guiOpening:Z"))
    private boolean moreanimation$pauseBrain(EntityMaid maid) {
        if (maid.guiOpening) return true;
        if (MaidSackState.of(maid).active()) {
            SackMobility.look(maid);
            return true;
        }
        return moreanimation$holdingPosition(maid);
    }

    @Unique
    private static boolean moreanimation$holdingPosition(EntityMaid maid) {
        return StandingHandEvent.controls(maid) || HeartCircle.controls(maid) || GroomingSession.controls(maid);
    }

    @Inject(method = "teleportToOwner", at = @At("HEAD"), cancellable = true)
    private void moreanimation$noFollowTeleport(LivingEntity owner, CallbackInfoReturnable<Boolean> cir) {
        var maid = (EntityMaid) (Object) this;
        if (MaidSackState.of(maid).active() || moreanimation$holdingPosition(maid)) cir.setReturnValue(false);
    }
}
