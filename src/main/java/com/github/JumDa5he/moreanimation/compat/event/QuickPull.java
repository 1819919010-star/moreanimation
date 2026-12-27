package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;

/**
 * 保留空手靠近实体的快捷交互，真实按住和松开由同一名玩家维持。
 */
final class QuickPull {
    private QuickPull() {
    }

    static boolean allowed(ServerPlayer player, EntityMaid maid) {
        return player != null && maid != null && player.level() == maid.level() && player.isAlive() && !player.isSpectator()
                && player.getMainHandItem().isEmpty() && player.isShiftKeyDown() && !maid.isPassenger() && !maid.isVehicle()
                && player.distanceToSqr(maid) <= 4.5 * 4.5 && player.hasLineOfSight(maid)
                && InteractionAnimationGuard.canAcquire(maid) && !InteractionAnimationGuard.protectedMaid(maid)
                && !InteractionAnimationGuard.playerBusy(player.getUUID()) && !SustainedForceSessions.controlled(maid)
                && !MaidInteractionEvent.isMovementControlled(maid) && !MaidAnimationData.locksMovement(maid);
    }

    static void tug(ServerPlayer player, EntityMaid maid) {
        double dx = player.getX() - maid.getX();
        double dz = player.getZ() - maid.getZ();
        double distance = Math.hypot(dx, dz);
        if (distance <= .01) return;
        maid.setDeltaMovement(dx / distance, maid.getDeltaMovement().y + .2, dz / distance);
        maid.hurtMarked = true;
    }
}
