package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

/**
 * 只保存被临时解除的坐姿意图。拎起、投掷及速度在重新载入后均不重建。
 */
public final class LiftSeat {
    private static final String OWNER = "moreanimation_lift_seat_owner";

    private LiftSeat() {
    }

    static void suspend(EntityMaid maid) {
        if (!maid.isOrderedToSit() && !maid.isMaidInSittingPose() && !maid.isInSittingPose()) return;
        var owner = maid.getOwnerUUID();
        maid.setInSittingPose(false);
        if (owner != null && !maid.isOrderedToSit() && !maid.isMaidInSittingPose()) {
            maid.getPersistentData().putUUID(OWNER, owner);
        }
    }

    static boolean pending(EntityMaid maid) {
        var tag = maid.getPersistentData();
        if (!tag.hasUUID(OWNER)) return false;
        if (tag.getUUID(OWNER).equals(maid.getOwnerUUID()) && maid.isAlive()
                && !maid.isMaidInSittingPose() && !maid.isOrderedToSit()) return true;
        tag.remove(OWNER);
        return false;
    }

    /**
     * 玩家指令与后续行为优先。实体反序列化期间设置的姿势不是新指令。
     */
    public static void seatChanged(EntityMaid maid) {
        if (!maid.level().isClientSide && maid.isAddedToLevel()) maid.getPersistentData().remove(OWNER);
    }

    /**
     * 若配对接管了移动，由配对结束流程恢复同一份坐姿意图。
     */
    public static boolean transfer(EntityMaid maid) {
        if (!pending(maid)) return false;
        maid.getPersistentData().remove(OWNER);
        return true;
    }

    /**
     * 兼顾落地受伤、投掷时间较长、卸载后重进的情况，不延长移动限制。
     */
    public static void retry(EntityMaid maid) {
        if (!pending(maid) || SustainedForceSessions.controlled(maid)
                || SustainedForceSessions.deferPosture(maid)) return;
        if (SustainedForceMath.supported(maid)) restore(maid);
    }

    static void restore(EntityMaid maid) {
        if (!pending(maid) || maid.isInWaterOrBubble() || maid.isInLava()
                || ForceMovement.protectedMovement(maid) || !ForceMovement.canPauseNavigation(maid)) return;
        maid.setInSittingPose(true);
        maid.getPersistentData().remove(OWNER);
    }
}
