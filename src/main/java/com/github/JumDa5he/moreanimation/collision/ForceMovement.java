package com.github.JumDa5he.moreanimation.collision;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.BrokenLegEvent;
import com.github.JumDa5he.moreanimation.compat.event.EarPullEvent;
import com.github.JumDa5he.moreanimation.compat.event.HugAnimationEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidInteractionEvent;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.tartaricacid.touhoulittlemaid.entity.item.EntityChair;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;

import static com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig.*;

/**
 * 判断本次受力能否占用部位、改变支撑、暂停导航或移动根节点。
 */
final class ForceMovement {
    private ForceMovement() {
    }

    static boolean available(ServerPlayer player, EntityMaid maid, HitRegion region) {
        if (!ActivePushPullTarget.allowed(player, maid) || player.containerMenu != player.inventoryMenu
                || maid.noPhysics || protectedMovement(maid)) return false;
        var lease = InteractionAnimationGuard.type(maid);
        if (lease != null) {
            switch (lease) {
                case GROOM_WAITING, GROOMING, MAID_PAIR, EAR_PULL, HAIR_PULL, PETTING, TAIL_STEP, FLICK -> {
                    return false;
                }
                case HAND -> {
                    if (region.arm()) return false;
                }
                case FACE -> {
                    if (region == HitRegion.HEAD || region.ear()) return false;
                }
                case TAIL -> {
                    if (region == HitRegion.TAIL) return false;
                }
            }
        }
        if (region.arm()) {
            boolean main = region.left() == (maid.getMainArm() == HumanoidArm.LEFT);
            var hand = main ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            if ((maid.isUsingItem() && maid.getUsedItemHand() == hand)
                    || (maid.swinging && maid.swingingArm == hand)) return false;
        }
        // 拉耳正在拖动时，其他动画可以暂时取得显示权，真实的抓耳会话仍拥有头部。
        return !(region == HitRegion.HEAD || region.ear()) || !earOccupied(maid);
    }

    private static boolean earOccupied(EntityMaid maid) {
        return EarPullEvent.controls(maid) || MaidAnimationData.activeAction(maid).startsWith("ear_pull_");
    }

    static boolean rootAllowed(EntityMaid maid) {
        return ROOT_MOVEMENT.get() && maid.isAlive() && !maid.isRemoved() && !protectedMovement(maid)
                && canPauseNavigation(maid) && maid.onGround() && !maid.isInWaterOrBubble()
                && !maid.isInLava() && !maid.onClimbable() && !maid.isFallFlying();
    }

    static boolean protectedMovement(EntityMaid maid) {
        return maid.getTarget() != null || maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                || maid.hurtTime > 0 && !(SustainedForceSessions.controlled(maid) && GripImpact.ownHurt(maid))
                || MaidAnimationData.activePriority(maid) >= MaidAnimationData.PRIORITY_INJURED
                || BrokenLegEvent.isMovementSlowed(maid) || HugAnimationEvent.isHandHoldConflict(maid);
    }

    static boolean canPauseNavigation(EntityMaid maid) {
        return !seatedOrSleeping(maid) && maid.animationId == 0 && freeToMove(maid);
    }

    static boolean seatedOrSleeping(EntityMaid maid) {
        return maid.isSleeping() || maid.isPassenger() || maid.isOrderedToSit()
                || maid.isInSittingPose() || maid.isMaidInSittingPose();
    }

    private static boolean freeToMove(EntityMaid maid) {
        return !maid.noPhysics && !maid.isNoAi() && !maid.isVehicle()
                && !MaidSackState.of(maid).active() && InteractionAnimationGuard.type(maid) == null
                && !MaidInteractionEvent.isMovementControlled(maid) && !HugAnimationEvent.isHandHoldConflict(maid)
                && !maid.isLeashed() && !maid.isUsingItem()
                && !MaidAnimationData.locksMovement(maid) && !earOccupied(maid);
    }

    static boolean liftAllowed(EntityMaid maid) {
        return ROOT_MOVEMENT.get() && LIFT_ENABLED.get() && maid.isAlive() && !maid.isRemoved()
                && !protectedMovement(maid) && InteractionAnimationGuard.isIdleOrCuteAmbient(maid)
                && freeToMove(maid) && !maid.isNoGravity()
                && !maid.isInWaterOrBubble() && !maid.isInLava() && !maid.isFallFlying() && !maid.onClimbable()
                && (!maid.isPassenger() || maid.getVehicle() instanceof EntityChair);
    }

    /**
     * 真正承重后才解除坐姿或床位；不干预其他载具、战斗与已有互动的控制权。
     */
    static boolean detach(EntityMaid maid, LiftConstraint lift) {
        var standing = maid.getDimensions(Pose.STANDING).makeBoundingBox(maid.position());
        if (!maid.level().noCollision(maid, standing.deflate(.001).move(0, .04, 0))) return false;
        if (maid.isSleeping()) {
            // 已验证床面上方能容纳站姿。先替原版释放占位，避免起床时另选相邻方块造成横跳。
            var bed = maid.getSleepingPos().orElse(null);
            if (bed == null || !maid.level().hasChunkAt(bed)) return false;
            var state = maid.level().getBlockState(bed);
            if (state.isBed(maid.level(), bed, maid)) state.setBedOccupied(maid.level(), bed, maid, false);
            maid.clearSleepingPos();
            maid.stopSleeping();
            lift.wokenAt = maid.level().getGameTime();
        }
        if (maid.getVehicle() instanceof EntityChair) maid.removeVehicle();
        LiftSeat.suspend(maid);
        return canPauseNavigation(maid);
    }

}
