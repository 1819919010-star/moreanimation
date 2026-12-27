package com.github.JumDa5he.moreanimation.client;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** 两种玩家骨架共用落脚位置、时序与膝盖弯曲平面。 */
public record FootGoal(boolean left, Vec3 contact, double age) {
    private static double smooth(double t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    public Vec3 sole(Vec3 rest) {
        double reach = smooth(age / 11);
        double lift = smooth(age / 7) * (1 - smooth((age - 8) / 4.6));
        return rest.lerp(contact, reach).add(0, lift * .32, 0);
    }

    record Shoe(Vec3 sole, float pitch) {}

    /** 方块腿先屈膝抬脚，脚尖上翘后在压痕上方短暂停留，尾巴压扁时迅速踩平。 */
    Shoe vanilla(Vec3 rest, Vec3 forward, double unit) {
        if (age >= 12.6) return new Shoe(contact, 0);
        double rise = smooth(age / 7.2);
        double swing = smooth((age - 1.4) / 8.2);
        double stamp = smooth((age - 9.5) / 3.1);
        double lift = rise * (1 - stamp);
        Vec3 aim = rest.lerp(contact, swing);
        double peak = Math.max(rest.y + 9.6 * unit, contact.y + 4.5 * unit);
        double y = Mth.lerp(stamp, Mth.lerp(rise, rest.y, peak), contact.y);
        // 足部在抬膝阶段向前划弧。下踩前消除前移量，让鞋底沿竖直方向落到尾节上。
        Vec3 sole = new Vec3(aim.x, y, aim.z).add(forward.scale(2.5 * unit * rise * (1 - smooth((age - 6) / 3.5))));
        float pitch = (float) (lift * Math.toRadians(-18 + 28 * smooth((age - 6.5) / 3.5)));
        return new Shoe(sole, pitch);
    }

    public Vec3 knee(Vec3 hip, Vec3 ankle, Vec3 forward, double thigh, double shin) {
        Vec3 axis = ankle.subtract(hip);
        double length = axis.length();
        if (length < 1.e-5) return hip.add(forward.scale(thigh));
        axis = axis.scale(1 / length);
        Vec3 pole = forward.add(forward.z * (left ? .14 : -.14), 0, forward.x * (left ? -.14 : .14));
        Vec3 bend = pole.subtract(axis.scale(axis.dot(pole))).normalize();
        double t = thigh / (thigh + shin);
        double span = Math.min(length, thigh + shin);
        double along = Mth.clamp((span * span + thigh * thigh - shin * shin) / (2 * span), 0, thigh);
        double height = Math.sqrt(Math.max(0, thigh * thigh - along * along));
        return hip.add(axis.scale(along + (length - span) * t)).add(bend.scale(height));
    }
}
