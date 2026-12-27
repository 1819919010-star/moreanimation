package com.github.JumDa5he.moreanimation.hand;

/** 单位是游戏刻。蓄力包含起手，蓄力期间暂停的时间不计入手部动画进度。 */
public final class FlickTiming {
    public static final int READY = 5;
    // 中指在 0.30～0.33 秒弹开，第 7 刻命中，余下的动作只负责收手。
    public static final int CONTACT = 7;
    public static final int LENGTH = 20;
    public static final int CHARGING = -1;

    private FlickTiming() {
    }

    public static int impact(int heldTicks) {
        return CONTACT + Math.max(0, heldTicks - READY);
    }

    public static int finish(int heldTicks) {
        return LENGTH + Math.max(0, heldTicks - READY);
    }

    public static float frame(float elapsed, int heldTicks) {
        float tick = Math.max(0, elapsed);
        if (heldTicks == CHARGING || tick <= heldTicks) return Math.min(READY, tick);
        return Math.min(LENGTH, tick - Math.max(0, heldTicks - READY));
    }

    public static float damage(int heldTicks) {
        return Math.max(1, heldTicks / 20f);
    }

    public static String reaction(int heldTicks) {
        return heldTicks > 100 ? "flick_fall" : heldTicks > 40 ? "flick_rub" : "flick_light";
    }
}
