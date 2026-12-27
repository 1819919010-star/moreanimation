package com.github.JumDa5he.moreanimation.collision;

import net.minecraft.util.Mth;

/** 滚轮每次只选择一个有界档位。实际支点在服务端平滑靠近目标，仍受会话长度和实体碰撞约束。 */
public final class GripReach {
    public static final int NEAR = -3, FAR = 8;
    private double current = Double.NaN;
    private int setting;

    public static int scroll(int previous, double delta) {
        if (!Double.isFinite(delta) || delta == 0) return previous;
        int steps = (int) Math.copySign(Math.max(1, Math.round(Math.min(Math.abs(delta), FAR - NEAR))), delta);
        return Mth.clamp(previous - steps, NEAR, FAR);
    }

    public static double radius(int steps) {
        return (17 + 2 * Mth.clamp(steps, NEAR, FAR)) * .1;
    }

    void select(int steps) { setting = Mth.clamp(steps, NEAR, FAR); }

    void reset() { current = Double.NaN; }

    double step(double start, double vertical, double limit, double climb) {
        // 视线接近竖直时给上升和网络插值留出距离，回到平视自动恢复玩家选择的档位。
        double reach = Math.max(.75, limit - .36);
        double safe = Math.sqrt(Math.max(.75 * .75, reach * reach - vertical * vertical));
        double goal = Math.min(radius(setting), safe);
        goal = Mth.lerp(climb, goal, Math.min(goal, 1.42));
        if (!Double.isFinite(current)) current = Mth.clamp(start, radius(NEAR), radius(FAR));
        double delta = goal - current;
        double rate = climb > .1 || current > safe ? .24 : .118;
        current += Mth.clamp(delta * .39, -rate, rate);
        if (Math.abs(goal - current) < .003) current = goal;
        return current;
    }
}
