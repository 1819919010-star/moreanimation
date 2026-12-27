package com.github.JumDa5he.moreanimation.collision;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

import static com.github.JumDa5he.moreanimation.collision.SustainedForceMath.*;

/** 用原有分步计算核对合并后的速度、位置、半径偏心和服务端候选边界。 */
public final class GripArithmeticCheck {
    public static void main(String[] args) {
        springs();
        for (String name : new String[]{"Ear", "LeftEar", "le_ft.e-a r", "rabbitEarR", "左耳朵", "右耳尖", "Tail8",
                "狐尾根", "Weiba", "WB1", "W-B.2", "LeftHEar", "Body", "LeftForeArm", "bad!Tail", "EarRing", ""}) {
            boolean valid = AppendageNames.valid(HitRegion.TAIL, name) || AppendageNames.valid(HitRegion.EAR_LEFT, name)
                    || AppendageNames.valid(HitRegion.EAR_RIGHT, name);
            if (valid != AppendageNames.candidate(name)) throw new AssertionError("耳尾候选不同 " + name);
        }
        var random = new Random(231);
        for (int i = 0; i < 4096; i++) {
            Vec3 a = point(random), b = i % 20 == 0 ? a : point(random);
            Vec3 error = point(random), lead = i % 7 == 0 ? Vec3.ZERO : point(random);
            double speed = i % 13 == 0 ? 0 : random.nextDouble() * 1.3;
            equal(approach(a, b, speed), a.add(limit(b.subtract(a), speed)));
            equal(limited(a.x, a.y, a.z, speed), limit(a, speed));
            double fraction = (i % 37) / 36.;
            equal(approach(a, b, fraction, speed), approach(a, a.lerp(b, fraction), speed));
            if (projection(b, a, lead) != b.subtract(a).dot(lead)) throw new AssertionError("轴向投影变化");
            equal(carryVelocity(a, b, error, lead, speed), reference(a, b, error, lead, speed));

            double angle = random.nextDouble() * 360 - 180;
            double c = Math.cos(Math.toRadians(angle)), s = Math.sin(Math.toRadians(angle));
            equal(rotatedOffset(a, b, c, s), a.add(rotate(b, angle)));
            Vec3 f = new Vec3(-s, 0, c), r = new Vec3(-c, 0, -s);
            double radius = 1.1 + 2 * random.nextDouble();
            double side = Math.max(-.5, Math.min(.5, a.dot(r)));
            double depth = Math.max(-.28, Math.min(Math.max(0, Math.min(.32, radius - 2.04)), a.dot(f)));
            equal(gripBias(a, f, r, radius), r.scale(side).add(f.scale(depth)));

            var box = new AABB(a, b);
            var player = new AABB(error.scale(6), lead.scale(6));
            range(box, player);
            range(box, player.move(box.maxX + 4.06 - player.minX, 0, 0));
        }
        System.out.println("通过 4096 组抓点运动、速度、转向、偏心及 8192 组候选碰撞箱对照");
    }

    /** 跳过可见帧和延迟收包之后，解析弹簧必须仍与逐刻采样一致。 */
    private static void springs() {
        for (double ratio : new double[]{.18, .64, .95, 1.0}) {
            var direct = new CollisionSpring();
            var live = new CollisionSpring.Timeline(0, .71, 11, ratio);
            var delayed = new CollisionSpring.Timeline(0, .71, 11, ratio);
            for (int tick = 0; tick < 180; tick++) {
                double before = direct.position();
                if (tick != 0) direct.advance(CollisionSpring.TICK_SECONDS, .71, 11, ratio);
                if (tick == 0 || tick == 7 || tick == 24 || tick == 169) {
                    double force = tick == 7 ? -.48 : .53;
                    direct.impulse(force, .71, 11, ratio);
                    live.impulseAt(tick, force);
                    delayed.sampleThrough(tick + 3);
                    delayed.impulseAt(tick, force);
                }
                live.sampleThrough(tick);
                if (live.previous() != before || live.current() != direct.position())
                    throw new AssertionError("弹簧偏移变化 " + tick);
                if (tick % 11 == 0) {
                    delayed.sampleThrough(tick);
                    if (delayed.previous() != live.previous() || delayed.current() != live.current()
                            || delayed.velocity() != live.velocity()) throw new AssertionError("延迟冲量结算错误 " + tick);
                }
            }
        }
    }

    private static Vec3 point(Random r) {
        return new Vec3(r.nextDouble() * 2 - 1, r.nextDouble() * 2 - 1, r.nextDouble() * 2 - 1);
    }

    private static void range(AABB box, AABB player) {
        if (CollisionContacts.withinSampleRange(box, player) != box.inflate(4 + ContactImpact.RELEASE_SLOP).intersects(player))
            throw new AssertionError("候选范围改变");
    }

    private static void equal(Vec3 a, Vec3 b) {
        if (!(a.distanceToSqr(b) < 1.e-24)) throw new AssertionError("运动偏差 " + a + " 和 " + b);
    }

    private static Vec3 reference(Vec3 velocity, Vec3 motion, Vec3 error, Vec3 lead, double speed) {
        Vec3 moving = new Vec3(motion.x, 0, motion.z);
        Vec3 prior = new Vec3(velocity.x, 0, velocity.z);
        double turning = smooth(.018, .16, lead.horizontalDistance());
        double damping = .235 - .085 * turning;
        Vec3 wanted = prior.subtract(moving).scale(damping).add(error.scale(.37 + .23 * turning)).add(lead.scale(.858));
        wanted = limit(wanted, speed).add(moving);
        double rapid = smooth(.44, .65, Math.max(lead.horizontalDistance(), prior.subtract(moving).horizontalDistance()));
        double change = Math.min(speed * (.52 + .17 * rapid), .265 + .16 * rapid) + Math.min(.28, moving.length() * .64);
        return limit(prior.add(limit(wanted.subtract(prior), change)), speed + moving.length());
    }
}
