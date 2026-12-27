package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.ForceSessionFrame;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import net.minecraft.world.phys.Vec3;

/**
 * 抓点的主动关节目标。角度由视线相对起点的偏移决定，力矩只负责负载向身体传递。
 */
final class GripArticulation {
    double headRoll, headPitch, headYaw, chestSide, chestForward, chestTwist;
    private double hipSide, hipForward, priorHipSide, priorHipForward;

    private static double curve(double angle) {
        return Math.tanh(Math.copySign(Math.max(0, Math.abs(angle) - .14), angle) / 8.5);
    }

    private static double right(Vec3 v, double c, double s) {
        return -v.x * c - v.z * s;
    }

    private static double forward(Vec3 v, double c, double s) {
        return -v.x * s + v.z * c;
    }

    void advance(ForceSessionFrame frame, long tick, float bodyYaw, boolean seated, boolean sleeping, boolean releasing) {
        var axis = frame.axialDirection();
        var angles = frame.dragAngles();
        double yaw = Math.toRadians(bodyYaw), c = Math.cos(yaw), s = Math.sin(yaw);
        double xr = right(axis, c, s), zf = forward(axis, c, s);
        double lr = curve(right(angles, c, s)), fb = curve(forward(angles, c, s)), up = curve(angles.y);
        double age = Math.max(0, tick - frame.startTick());
        double ramp = Math.min(1, age / 5.);
        ramp *= ramp * (3 - 2 * ramp);
        var region = frame.region();
        // 首先给命中关节留下动作幅度。斜拉时平顺地交出一部分前后俯仰给侧倾。
        headRoll = Math.max(-35, Math.min(35, 35 * lr + xr * 31 * ramp));
        headPitch = (zf * (zf < 0 ? 34 : 29) * ramp) * (1 - .63 * Math.abs(lr)) + 29 * fb - 27 * up;
        headPitch = Math.max(-36, Math.min(32, headPitch));
        headYaw = 8 * lr + 3 * xr * ramp;
        if (region == HitRegion.HEAD) {
            double freedom = 1 - .68 * frame.traction().load();
            headPitch *= freedom;
            headRoll *= freedom;
            headYaw *= freedom;
        }
        double total = Math.sqrt(headPitch * headPitch + headRoll * headRoll + headYaw * headYaw);
        if (total > 40) {
            double scale = 40 / total;
            headPitch *= scale;
            headRoll *= scale;
            headYaw *= scale;
        }

        double side = 1.04 * xr + 1.32 * lr, fore = 1.04 * zf + 1.11 * fb - .92 * up;
        double length = Math.max(1, Math.hypot(side, fore));
        side = side / length * ramp;
        fore = fore / length * ramp;
        double transfer = Math.min(1, frame.rootVelocity().horizontalDistance() * 12);
        double body = frame.traction().transfer();
        double share = switch (region) {
            case CHEST -> 1.18;
            case WAIST -> .85;
            case TAIL -> .86 * body;
            case EAR_LEFT, EAR_RIGHT -> .28 * body;
            case HEAD -> .23 + .18 * Math.max(Math.abs(lr), Math.abs(up));
            default -> region.arm() ? (region.segment() == 0 ? .73 : region.segment() == 1 ? .46 : .33)
                    : (region.segment() == 0 ? .56 : .33);
        };
        // 胸肩的弹簧稍晚承力，骨盆再迟一层，最终使用角色当前转向。
        share += transfer * (1 - share) * .31 * body;
        chestSide = side * share;
        chestForward = fore * share;
        double shoulder = region.arm() ? (region.left() ? -1 : 1) * zf * (region.segment() == 0 ? .38 : .15) : 0;
        chestTwist = Math.tanh(6 * frame.torque().y) * share + shoulder * ramp;
        double hipShare = region.appendage() ? (region.ear() ? .10 : 1.10) * body :
                region == HitRegion.WAIST ? 1 : region == HitRegion.CHEST ? .83 :
                        region.leg() ? (region.segment() == 0 ? .83 : .54) : .22;
        double lag = Math.max(0, Math.min(1, (age - 3) / 5.));
        double hipLimit = sleeping ? 0 : seated ? 9 : 23;
        priorHipSide = hipSide;
        priorHipForward = hipForward;
        double target = releasing ? 0 : hipLimit * hipShare * lag;
        hipSide += (target * side - hipSide) * .24;
        hipForward += (target * fore - hipForward) * .24;
    }

    float hipRoll(float partial) {
        return (float) Math.toRadians(priorHipSide + (hipSide - priorHipSide) * partial);
    }

    float hipPitch(float partial) {
        return (float) Math.toRadians(priorHipForward + (hipForward - priorHipForward) * partial);
    }
}
