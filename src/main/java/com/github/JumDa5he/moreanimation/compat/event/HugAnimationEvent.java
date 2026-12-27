package com.github.JumDa5he.moreanimation.compat.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

/**
 * 保留外部调用入口，拥抱和摸头由同一组配对会话管理。
 */
public final class HugAnimationEvent {
    private HugAnimationEvent() {
    }

    public static boolean isHandHoldConflict(EntityMaid maid) {
        return MaidInteractionEvent.isHugging(maid);
    }

    public static void stopForSack(EntityMaid maid) {
        if (isHandHoldConflict(maid)) MaidInteractionEvent.cancelSessionsFor(maid);
    }
}
