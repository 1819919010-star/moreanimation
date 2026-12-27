package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.HitRegion;

import static com.github.JumDa5he.moreanimation.collision.SustainedForceMath.smooth;

/** 肩与髋先发力，手腕和鞋尖略晚回摆。只给自由肢体的解析解提供方向和屈曲量。 */
final class GripStruggle {
    record Limb(float out, float fore, float tuck, float tip) {}
    private static final Limb STILL = new Limb(0, 0, 0, 0);
    private final HitRegion held;
    private final double offset;
    private long since = Long.MIN_VALUE;
    private double stage, intensity, phase;
    private float side, twist, nod, lastSide, lastTwist, lastNod;

    GripStruggle(HitRegion held, int seed) {
        this.held = held;
        offset = (seed & 255) * Math.PI / 128.;
    }

    void step(long tick, boolean suspended, double strength) {
        lastSide = side;
        lastTwist = twist;
        lastNod = nod;
        if (!suspended) {
            side = twist = nod = 0;
            since = Long.MIN_VALUE;
            intensity = 0;
            return;
        }
        if (since == Long.MIN_VALUE || tick < since) since = tick;
        long elapsed = tick - since;
        // 每五秒有三秒挣扎，两端各用数刻平滑起落。不同回合略微改变节奏。
        stage = elapsed % 100 - 40;
        intensity = strength * smooth(0, 7, stage) * (1 - smooth(51, 60, stage));
        phase = offset + elapsed / 100 * 1.73;
        // 胸腰相反扭转，头部回摆稍晚，避免整个人等速左右摆动。
        double beat = stage * .41 + phase + .36 * Math.sin(stage * .19);
        side = (float)(intensity * Math.sin(beat));
        twist = (float)(intensity * Math.cos(beat * 1.19 - .31));
        nod = (float)(intensity * Math.sin(beat - 1.12));
    }

    float side(float t) { return lastSide + (side-lastSide)*t; }
    float twist(float t) { return lastTwist + (twist-lastTwist)*t; }
    float nod(float t) { return lastNod + (nod-lastNod)*t; }
    boolean heldEar(boolean left) { return held.ear() && held.left()==left; }
    float neck(float t) {
        return held == HitRegion.HEAD || held.ear() ? 0 : nod(t);
    }

    Limb sample(boolean arm, boolean left) {
        if (intensity <= 0 || (arm ? held.arm() : held.leg()) && held.left() == left) return STILL;
        double sign = left ? 1 : -1;
        double theta = stage * (arm ? .60 : .51) + phase + (left ? 0 : 2.82) + (arm ? 0 : 2.27);
        theta += .39 * Math.sin(stage * .21 + phase + sign * .44);
        double gain = intensity * (.87 + .13 * Math.cos(stage * .15 + phase + sign));
        double lift = .5 + .5 * Math.sin(theta);
        double pull = .5 + .5 * Math.sin(theta - .88);
        double flick = Math.sin(theta - 1.31);
        double out = arm ? .09 + .76 * lift : .04 + .37 * lift;
        double front = arm ? .21 + .87 * Math.cos(theta) : .83 * Math.cos(theta) - .09;
        return new Limb((float)(sign * out * gain), (float)(front * gain),
                (float)((arm ? .36 : .29) * pull * gain), (float)(.43 * flick * gain));
    }
}
