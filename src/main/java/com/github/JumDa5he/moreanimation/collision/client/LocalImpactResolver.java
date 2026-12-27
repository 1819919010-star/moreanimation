package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.LocalImpactProfile;

/** 身体弹簧和肢段求解共用服务端所选部位的同一份受力分配。 */
final class LocalImpactResolver {
    private LocalImpactResolver() {}

    /** 头颈三个自由度分别标定，角度、角速度与频率的单位依次为度、度每秒、赫兹。 */
    record Axis(double lower, double upper, double speed, double hz, double damping) {}
    static final Axis NECK_PITCH = new Axis(-27, 23, 580, 1.65, .72);
    static final Axis NECK_ROLL = new Axis(-23, 23, 500, 1.55, .75);
    static final Axis NECK_YAW = new Axis(-12, 12, 210, 1.35, .78);
    static final float NECK_SHARE = .48f;
    static final double NECK_PITCH_PRESSURE = .57, NECK_PITCH_LEVER = 4.52;
    static final double NECK_PRESSURE = 1.12, NECK_LEVER_GAIN = 5.2, NECK_TWIST_GAIN = 7.4;

    static LocalImpactProfile forRegion(HitRegion region) { return LocalImpactProfile.of(region); }
}
