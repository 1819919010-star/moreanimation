package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

public final class CollisionReactionGuard {
    private CollisionReactionGuard() {}

    public static boolean blocked(EntityMaid maid) {
        return blockReason(maid) != null;
    }

    public static String blockReason(EntityMaid maid) {
        if (maid == null || !maid.isAlive() || maid.isRemoved() || maid.isDeadOrDying()) return "实体失效";
        if (com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid).active() && !com.github.JumDa5he.moreanimation.sack.SackConfig.EXTERNAL_IMPACT.get()) return "麻袋受力已关闭";
        return null;
    }
}
