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
        double side = playerLeft ? -.052 : .052;
        double share = Math.max(.38, Math.min(.62, arm / (arm + reach)));
        Vec3 center = player.lerp(maid, share).add(forward.z * side, -.027, -forward.x * side);
        if (!rigid && natural.distanceToSqr(center) < .40) center = center.lerp(natural, .14);
        Vec3 difference = center.subtract(player);
        double playerDistance = difference.length(), limit = arm * .982 + .032;
        if (playerDistance > limit) {
            center = player.add(difference.x / playerDistance * limit, difference.y / playerDistance * limit,
                    difference.z / playerDistance * limit);
        }
        difference = center.subtract(maid);
        double length = difference.length();
        if (length < .0001) return maid.add(-forward.x * reach, -forward.y * reach, -forward.z * reach);
        if (rigid || length > reach * .985) {
            double ratio = reach * (rigid ? 1 : .985) / length;
            center = maid.add(difference.x * ratio, difference.y * ratio, difference.z * ratio);
        }
        return center;
    }

    /** 手肘的弯曲面偏向体侧与下方，防止交叉或伸直瞬间翻肘。 */
    public Solution solve(Vec3 shoulder, Vec3 goal, double upper, double lower, Vec3 forward, boolean left) {
        if (!Double.isFinite(upper + lower) || upper < .004 || lower < .004) return null;
        // 两侧每帧都要求解，直接写入该会话的目标和肘尖引导向量，不保留临时世界坐标。
        double x = goal.x - shoulder.x, y = goal.y - shoulder.y, z = goal.z - shoulder.z;
        double squared = x * x + y * y + z * z;
        double distance = Math.sqrt(squared);
        double reach = upper + lower;
        double length = Math.max(.38 * reach, Math.min(.997 * reach, distance));
        if (squared < .000001) {
            x = forward.x;
            y = forward.y - .3;
            z = forward.z;
            distance = Math.sqrt(x * x + y * y + z * z);
        }
        if (distance < .0001) target.zero();
        else target.set((float) (x / distance * length), (float) (y / distance * length), (float) (z / distance * length));
        double side = left ? .64 : -.64;
        pole.set((float) (forward.z * side - forward.x * .31), (float) (-1 - forward.y * .31),
                (float) (-forward.x * side - forward.z * .31));
        if (!triangle.solve(zero, target, (float)upper, (float)lower, pole)) return null;
        var elbow = triangle.knee;
        var palm = triangle.ankle;
        return new Solution(shoulder.add(elbow.x, elbow.y, elbow.z), shoulder.add(palm.x, palm.y, palm.z));
    }
}
