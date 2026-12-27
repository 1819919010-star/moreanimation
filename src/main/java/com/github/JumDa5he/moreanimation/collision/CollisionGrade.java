package com.github.JumDa5he.moreanimation.collision;

import static com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket.Grade;

/** 按朝向接触面的真实接近速度分级。擦肩或同向同行不借用疾跑姿态。 */
final class CollisionGrade {
    private CollisionGrade() {}

    static Grade select(double speed, double alignment, double full, boolean sprinting) {
        if (alignment < .55 || speed < full * .40) return Grade.LIGHT;
        return sprinting && alignment >= .67 && speed >= full * .72 ? Grade.SPRINT : Grade.WALK;
    }

    static float strength(Grade grade, float original, double speed, double minimum, double full, double alignment) {
        if (grade == Grade.SPRINT) return 1;
        double t = Math.max(0, Math.min(1, (speed - minimum) / Math.max(.001, .71 * full - minimum)));
        double walk = t * t * (3 - 2 * t);
        if (grade == Grade.LIGHT) return (float)Math.min(.32, original);
        double transfer = Math.max(0, Math.min(1,(alignment-.55)/.18)) * Math.max(0,Math.min(1,(speed/full-.40)/.18));
        return (float)(Math.min(.32,original) + transfer * (walk - Math.min(.32,original)));
    }
}
