package com.github.JumDa5he.moreanimation.collision;

import net.minecraft.util.Mth;

import static com.github.JumDa5he.moreanimation.collision.SustainedForceMath.smooth;

/** 向下转动的短行程和方块法向速度。单位分别为度每刻、格每刻。 */
public final class GripImpactMotion {
    private double last, older, speed;
    private int drive, rest;

    public void clear() {
        last = older = speed = 0;
        drive = rest = 0;
    }

    /** 玩家跳跃、飞行或下台阶不会产生俯仰角增量。回抬立即收力，同一行程只施力一次。 */
    public void sample(double degrees, double threshold, boolean releasing) {
        if (!Double.isFinite(degrees) || !Double.isFinite(threshold) || degrees < -1.5) {
            clear();
            return;
        }
        if (!releasing) {
            if (drive > 0) drive--;
            if (rest > 0) rest--;
        }
        double down = Mth.clamp(degrees, 0, 30);
        double arc = down + last + older;
        double peak = Math.max(down, Math.max(last, older));
        if (down > threshold * .55 && peak >= threshold && arc >= Math.max(12, 2.35 * threshold)) {
            double rate = Math.max(arc / 3., .70 * peak + .10 * arc);
            double velocity = .56 + .48 * smooth(threshold, threshold + 9, rate);
            if (rest == 0) {
                drive = 4;
                rest = 9;
                speed = velocity;
            } else if (drive > 0) speed = Math.max(speed, velocity);
        }
        older = last;
        last = down;
    }

    public double downwardSpeed() {
        return drive == 0 ? 0 : speed * (drive == 1 ? .80 : 1);
    }

    public static double normalSpeed(double previous, double requested) {
        if (!Double.isFinite(previous) || !Double.isFinite(requested)) return 0;
        double closing = Math.abs(requested);
        if (closing < .10 || previous * requested <= 0) return closing;
        return Math.max(closing, Math.min(closing + .18, .8 * Math.abs(previous)));
    }

    /** 擦墙的切向位移不计伤害。甩出落地时只有明确的向下碰撞才计入少量剩余动量。 */
    public static double strength(double wall, double down, double horizontal, boolean slam, boolean thrown) {
        if (!Double.isFinite(wall) || !Double.isFinite(down) || !Double.isFinite(horizontal)) return 0;
        double ground = slam ? down : thrown && down > .28 ? down + Math.min(.12, .21 * horizontal) : 0;
        // 室内短半径摆动的速度较低。只放宽有真实横向阻挡的正撞，落地仍用原阈值。
        double lateral = wall >= .285 ? .435 + (wall - .285) * .91 : 0;
        double normal = Math.max(lateral, ground);
        return normal < .435 ? 0 : 1 + 3 * smooth(.435, 1.02, normal) + 3 * smooth(1.02, 1.5, normal);
    }
}
