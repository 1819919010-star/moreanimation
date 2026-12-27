package com.github.JumDa5he.moreanimation.collision.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** 双方共用同一个掌面目标。所有三角形在肩点附近计算，远离世界原点也不会丢失精度。 */
public final class HandLinkIk {
    public record Solution(Vec3 elbow, Vec3 palm) {}
    private final TwoBoneStepIk triangle = new TwoBoneStepIk();
    private final Vector3f zero = new Vector3f(), target = new Vector3f(), pole = new Vector3f();

    public static Vec3 forward(float yaw) {
        double angle = Math.toRadians(yaw);
        return new Vec3(-Math.sin(angle), 0, Math.cos(angle));
    }

    public static Vec3 left(Vec3 forward) { return new Vec3(forward.z, 0, -forward.x); }

    /** 优先保留双方的肩宽和自然手位，再把接触点限制在两侧的可达范围内。 */
    public static Vec3 meet(Vec3 player, double arm, Vec3 maid, double reach, Vec3 natural,
                            Vec3 forward, boolean playerLeft, boolean rigid) {
        Vec3 side = left(forward).scale(playerLeft ? 1 : -1);
        double share = Math.max(.38, Math.min(.62, arm / (arm + reach)));
        Vec3 center = player.lerp(maid, share).add(side.scale(-.052)).add(0, -.027, 0);
        if (!rigid && natural.distanceToSqr(center) < .40) center = center.lerp(natural, .14);
        Vec3 difference = center.subtract(player);
        if (difference.length() > arm * .982 + .032)
            center = player.add(difference.normalize().scale(arm * .982 + .032));
        difference = center.subtract(maid);
        double length = difference.length();
        if (length < .0001) return maid.add(forward.scale(-reach));
        if (rigid || length > reach * .985)
            center = maid.add(difference.scale(reach * (rigid ? 1 : .985) / length));
        return center;
    }

    /** 手肘的弯曲面偏向体侧与下方，防止交叉或伸直瞬间翻肘。 */
    public Solution solve(Vec3 shoulder, Vec3 goal, double upper, double lower, Vec3 forward, boolean left) {
        if (!Double.isFinite(upper + lower) || upper < .004 || lower < .004) return null;
        var delta = goal.subtract(shoulder);
        double reach = upper + lower;
        double length = Math.max(.38 * reach, Math.min(.997 * reach, delta.length()));
        if (delta.lengthSqr() < .000001) delta = forward.add(0, -.3, 0);
        delta = delta.normalize().scale(length);
        var hint = left(forward).scale(left ? .64 : -.64).add(0, -1, 0).subtract(forward.scale(.31));
        target.set((float)delta.x,(float)delta.y,(float)delta.z);
        pole.set((float)hint.x,(float)hint.y,(float)hint.z);
        if (!triangle.solve(zero, target, (float)upper, (float)lower, pole)) return null;
        var elbow = triangle.knee;
        var palm = triangle.ankle;
        return new Solution(shoulder.add(elbow.x, elbow.y, elbow.z), shoulder.add(palm.x, palm.y, palm.z));
    }
}
