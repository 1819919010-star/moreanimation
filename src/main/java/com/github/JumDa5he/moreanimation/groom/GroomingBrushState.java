package com.github.JumDa5he.moreanimation.groom;

/**
 * 暂停接触只清除连续刷动的证据，已累计的有效游戏刻保留到本场梳毛结束。
 */
public final class GroomingBrushState {
    public static final int FAVOR_TICKS = 400;
    public static final int CONTACT_GRACE = 2;
    public static final int COMFORT_COOLDOWN = 60;
    public static final int REVERSE_COOLDOWN = 12;

    public final BrushGrain grain = new BrushGrain();
    public int validBrushTicks;
    public int sequence = -1, stroke = -1, part = -1, tail = -1;
    public long contactAt = Long.MIN_VALUE, lastInput = Long.MIN_VALUE, lastRewardTick = Long.MIN_VALUE;
    public long lastComfort = -10000, lastReverse = -10000;
    public boolean contact;

    public void pause() {
        contact = false;
        part = tail = -1;
        grain.reset();
    }

    public boolean tick(long now, boolean allowed) {
        if (now == lastRewardTick) return false;
        lastRewardTick = now;
        if (!allowed || !contact || now < contactAt || now - contactAt > CONTACT_GRACE) return false;
        if (++validBrushTicks < FAVOR_TICKS) return false;
        validBrushTicks -= FAVOR_TICKS;
        return true;
    }
}
