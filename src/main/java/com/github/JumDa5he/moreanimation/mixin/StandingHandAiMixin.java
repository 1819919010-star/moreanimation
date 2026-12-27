package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import com.github.JumDa5he.moreanimation.compat.event.HeartCircle;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackMobility;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.LivingEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=EntityMaid.class,remap=false)
public abstract class StandingHandAiMixin {
    // TLM 在这里决定本刻是否推进女仆大脑。沿用这条分支，让 FoxDream 继续处理下游的 Brain.tick。
    @ModifyExpressionValue(method = "customServerAiStep()V", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;guiOpening:Z", remap = false),
            require = 1, allow = 1)
    private boolean moreanimation$pauseBrain(boolean guiOpening) {
        if (guiOpening) return true;
        EntityMaid maid = (EntityMaid) (Object) this;
        if (MaidSackState.of(maid).active()) {
            SackMobility.look(maid);
            return true;
        }
        return StandingHandEvent.controls(maid) || HeartCircle.controls(maid) || GroomingSession.controls(maid);
    }
    @Inject(method="teleportToOwner",at=@At("HEAD"),cancellable=true)
    private void moreanimation$noFollowTeleport(LivingEntity owner,CallbackInfoReturnable<Boolean> cir) {
        var maid = (EntityMaid)(Object)this;
        if (com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid).active() || StandingHandEvent.controls(maid)
                || com.github.JumDa5he.moreanimation.groom.GroomingSession.controls(maid)) cir.setReturnValue(false);
    }
}
