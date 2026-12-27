package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

import java.util.UUID;

public interface InteractionSnapshot extends MaidSnapshot {
    UUID token();

    boolean active();

    void update(EntityMaid maid);

    @Override
    default void apply(EntityMaid maid) {
        UUID current = InteractionAnimationGuard.session(maid);
        if (token().equals(current) || current == null && !active()) update(maid);
    }
}
