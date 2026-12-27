package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.control.JumpControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Mob.class)
public abstract class SackDriveMixin {
    @Redirect(method="serverAiStep", at=@At(value="INVOKE", target="Lnet/minecraft/world/entity/ai/control/MoveControl;tick()V"))
    private void moreanimation$sackSteering(MoveControl control) {
        if ((Object)this instanceof EntityMaid maid && MaidSackState.of(maid).active()) {
            // 只清理自主行走输入，保留击退、重力和碰撞写入的速度。
            maid.setXxa(0);
            maid.setYya(0);
            maid.setZza(0);
            maid.setSpeed(0);
            if (control.hasWanted()) control.setWantedPosition(maid.getX(), maid.getY(), maid.getZ(), 0);
        } else control.tick();
    }

    @Redirect(method="serverAiStep", at=@At(value="INVOKE", target="Lnet/minecraft/world/entity/ai/control/JumpControl;tick()V"))
    private void moreanimation$sackJump(JumpControl control) {
        control.tick();
        if ((Object)this instanceof EntityMaid maid && MaidSackState.of(maid).active()) maid.setJumping(false);
    }
}
