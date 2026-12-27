package com.github.JumDa5he.moreanimation.compat.event;

import java.util.Objects;
import java.util.UUID;

/**
 * 每次更换持绳者单独计时。旧的持续哭泣必须先收尾，避免新一轮解绑时丢失来源。
 */
final class RestraintCycle {
    enum Change {NONE, BEGIN, FINISH}

    private long start = Long.MIN_VALUE;
    private UUID holder;
    private boolean crying;
    private boolean soothed;

    Change step(boolean restrained, UUID current, long now) {
        if (!restrained && start == Long.MIN_VALUE) return Change.NONE;
        if (!restrained || start == Long.MIN_VALUE || !Objects.equals(holder, current)) {
            boolean finish = crying;
            reset(restrained, current, now);
            return finish ? Change.FINISH : Change.NONE;
        }
        if (!soothed && !crying && now - start >= CryingEvent.RESTRAINT_WAIT_TICKS) {
            crying = true;
            return Change.BEGIN;
        }
        return Change.NONE;
    }

    void comfort(boolean restrained, UUID current, long now) {
        reset(restrained, current, now);
        soothed = restrained;
    }

    private void reset(boolean restrained, UUID current, long now) {
        start = restrained ? now : Long.MIN_VALUE;
        holder = restrained ? current : null;
        crying = false;
        soothed = false;
    }
}
