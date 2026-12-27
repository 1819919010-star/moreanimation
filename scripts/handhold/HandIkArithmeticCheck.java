package com.github.JumDa5he.moreanimation.collision.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Objects;
import java.util.Random;

import static com.github.JumDa5he.moreanimation.collision.SustainedForceMath.limit;
import static com.github.JumDa5he.moreanimation.collision.SustainedForceMath.smooth;

/** 用优化前的逐步向量计算核对近距离、远坐标、左右侧和切换目标时复用的缓冲区。 */
public final class HandIkArithmeticCheck {
    private static Vec3 point(Random random) {
        return new Vec3(random.nextDouble() * 2 - 1, random.nextDouble() * 2 - 1, random.nextDouble() * 2 - 1);
    }

    public static void main(String[] args) {
        var random = new Random(231);
        var solver = new HandLinkIk();
        for (int i = 0; i < 8192; i++) {
            var base = i % 5 == 0 ? new Vec3(-29_000_000, 250, 29_000_000) : Vec3.ZERO;
            var player = base.add(point(random));
            var maid = i % 13 == 0 ? player : base.add(point(random));
            var natural = base.add(point(random));
            var forward = HandLinkIk.forward(random.nextFloat() * 360);
            boolean left = (i & 1) == 0, rigid = (i & 2) == 0;
            double arm = .08 + random.nextDouble(), reach = .04 + random.nextDouble();
            var target = HandLinkIk.meet(player, arm, maid, reach, natural, forward, left, rigid);
            if (!target.equals(referenceMeet(player, arm, maid, reach, natural, forward, left, rigid)))
                throw new AssertionError("接触点改变 " + i);
            var goal = i % 17 == 0 ? player : target;
            var actual = solver.solve(player, goal, arm, reach, forward, left);
            if (!Objects.equals(actual, referenceSolve(player, goal, arm, reach, forward, left)))
                throw new AssertionError("肘部或手腕落点改变 " + i);
            var delta = player.subtract(maid);
            var received = point(random);
            if (!GripProjection.toward(delta, forward, arm, received)
                    .equals(referenceToward(delta, forward, arm, received))) throw new AssertionError("视角补偿改变 " + i);
        }
        System.out.println("通过 8192 组掌心配对、肘腕落点和拎起跟随补偿对照。");
    }

    private static Vec3 referenceMeet(Vec3 player, double arm, Vec3 maid, double reach, Vec3 natural,
                            Vec3 forward, boolean playerLeft, boolean rigid) {
        Vec3 side = HandLinkIk.left(forward).scale(playerLeft ? 1 : -1);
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

    private static HandLinkIk.Solution referenceSolve(Vec3 shoulder, Vec3 goal, double upper, double lower, Vec3 forward, boolean left) {
        if (!Double.isFinite(upper + lower) || upper < .004 || lower < .004) return null;
        var triangle = new TwoBoneStepIk();
        var zero = new Vector3f();
        var target = new Vector3f();
        var pole = new Vector3f();
        var delta = goal.subtract(shoulder);
        double reach = upper + lower;
        double length = Math.max(.38 * reach, Math.min(.997 * reach, delta.length()));
        if (delta.lengthSqr() < .000001) delta = forward.add(0, -.3, 0);
        delta = delta.normalize().scale(length);
        var hint = HandLinkIk.left(forward).scale(left ? .64 : -.64).add(0, -1, 0).subtract(forward.scale(.31));
        target.set((float)delta.x,(float)delta.y,(float)delta.z);
        pole.set((float)hint.x,(float)hint.y,(float)hint.z);
        if (!triangle.solve(zero, target, (float)upper, (float)lower, pole)) return null;
        var elbow = triangle.knee;
        var palm = triangle.ankle;
        return new HandLinkIk.Solution(shoulder.add(elbow.x, elbow.y, elbow.z), shoulder.add(palm.x, palm.y, palm.z));
    }

    private static Vec3 referenceToward(Vec3 point, Vec3 forward, double speed, Vec3 received) {
        double d = point.horizontalDistance();
        if (d < .4 || !Double.isFinite(d)) return Vec3.ZERO;
        double face = point.dot(forward) / d;
        if (!Double.isFinite(face) || face <= .12 || !(speed > 0)) return Vec3.ZERO;
        Vec3 error = forward.scale(d).subtract(point.x, 0, point.z);
        // 区分视角变化和已同步、尚未插值到位的位移。只有同向的真实进度可以额外抵消网络滞后。
        double along = received.dot(error) / Math.max(.001, error.horizontalDistance());
        if (!Double.isFinite(along)) return Vec3.ZERO;
        double arrived = Math.min(.57, Math.min(.26*d, speed*.80)) * smooth(.025, .50, along);
        double max = Math.min(.60, Math.min(.24*d, speed)) + Math.min(arrived, Math.max(0, along));
        return limit(error.scale(.91), max).scale(smooth(.12, .46, face));
    }
}
