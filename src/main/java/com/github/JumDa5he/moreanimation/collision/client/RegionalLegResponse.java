package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 在当刻真实腿姿上改变膝面或鞋底目标；有落脚任务时由原有世界脚锁接管。
 */
final class RegionalLegResponse {
    private static final HitRegion[][] REGIONS = {
            {HitRegion.LEFT_THIGH, HitRegion.LEFT_SHIN, HitRegion.LEFT_FOOT},
            {HitRegion.RIGHT_THIGH, HitRegion.RIGHT_SHIN, HitRegion.RIGHT_FOOT}};
    final CollisionLegRig binding;
    private final CollisionLegRig.Sample sample = new CollisionLegRig.Sample();
    private final CollisionLegRig.Output prior = new CollisionLegRig.Output(), next = new CollisionLegRig.Output();
    private final TwoBoneStepIk ik = new TwoBoneStepIk();
    private final Vec3[] floor = new Vec3[2], anchor = new Vec3[2], targets = new Vec3[2];
    private final Vector3f[] force = {new Vector3f(), new Vector3f(), new Vector3f()};
    private final float[] twist = new float[3];
    private final Vector3f hip = new Vector3f(), knee = new Vector3f(), ankle = new Vector3f(), goal = new Vector3f(),
            a = new Vector3f(), b = new Vector3f(), pole = new Vector3f(), shaft = new Vector3f(), shoe = new Vector3f();
    private final Quaternionf soleTurn = new Quaternionf(), q = new Quaternionf(), copy = new Quaternionf();
    private final Matrix4f inverse = new Matrix4f(), upperInverse = new Matrix4f();
    private long tick = Long.MIN_VALUE;
    private int mask, support = -1;

    RegionalLegResponse(CollisionLegRig rig) {
        binding = rig;
    }

    static int activeSides(LimbImpactState physics) {
        int sides = 0;
        for (int s = 0; s < 2; s++)
            for (var r : REGIONS[s])
                if (physics.active(r)) {
                    sides |= 1 << s;
                    break;
                }
        return sides;
    }

    static void reportStep(EntityMaid maid, LimbImpactState physics, Vec3[] target, int swing) {
        for (int s = 0; s < 2; s++)
            for (var r : REGIONS[s])
                if (physics.active(r))
                    LimbImpactState.record(maid, r, target[s], true, true, s == swing ? "补偿步摆动脚 / 髋、膝、踝" : "补偿步锁定承重脚 / 髋、膝、踝");
    }

    void draw(EntityMaid maid, LimbImpactState physics, int sides, PoseStack stack, float partial) {
        long now = maid.level().getGameTime();
        if (now != tick) {
            if (now == tick + 1) prior.set(next);
            else {
                prior.zero();
                anchor[0] = anchor[1] = null;
            }
            tick = now;
            next.zero();
            mask = 0;
            if (!binding.capture(maid, stack, partial, sample)) return;
            boolean standing = CollisionLegMotion.standing(maid);
            boolean supported = standing && maid.walkAnimation.speed() <= .22f;
            support = -1;
            for (int s = 0; s < 2; s++) {
                if ((binding.availableSides() & (1 << s)) == 0) {
                    floor[s] = null;
                    continue;
                }
                var f = sample.legs[s];
                float length = f.hip.distance(f.knee) + f.knee.distance(f.ankle);
                Vec3 sole = sample.origin.add(f.sole.x, f.sole.y, f.sole.z);
                floor[s] = standing ? CollisionLegMotion.ground(maid, sole, Vec3.ZERO, length) : null;
                if (floor[s] != null && Math.abs(floor[s].y - sole.y) > .12 * length + .015) floor[s] = null;
            }
            if (supported) support = supportSide(sample, floor, sides);
            for (int s = 0; s < 2; s++) {
                boolean locked = support == s;
                if (!locked) anchor[s] = null;
                if (!locked && (sides & (1 << s)) == 0) continue;
                for (int i = 0; i < 3; i++) twist[i] = physics.amplitude(REGIONS[s][i], 1, force[i]);
                var hold = physics.hold;
                if (!locked && hold != null && hold.region().leg() && hold.region().left() == (s == 0)) {
                    int segment = hold.region().segment();
                    var f = sample.legs[s];
                    float length = f.hip.distance(f.knee) + f.knee.distance(f.ankle);
                    if (length > .05f && binding.materialPoint(sample, s, hold.frame.bone(), hold.frame.local(), a)
                            && hold.displacement(sample.origin, a, length * .84f, b)) {
                        force[segment].fma((segment == 0 ? 1.85f : 1.18f) / length, b);
                    }
                }
                if (solve(sample, s, locked, standing ? 1 : .70f, next)) {
                    if (hold != null && hold.region().leg() && hold.region().left() == (s == 0)) {
                        for (int j = s * 3; j < s * 3 + 3; j++) hold.limitJoint(prior.delta[j], next.delta[j], copy);
                    }
                    mask |= 1 << s;
                }
            }
        }
        if (mask != 0) binding.paint(prior, next, Mth.clamp(partial, 0, 1), mask, false);
        if (BoneHitDebug.enabled()) for (int s = 0; s < 2; s++)
            if ((sides & (1 << s)) != 0 && targets[s] != null) {
                String posture = support < 0 ? "无支撑锁" : support == 0 ? "左脚支撑" : "右脚支撑";
                for (int i = 0; i < 3; i++)
                    if (physics.active(REGIONS[s][i])) {
                        String joint = i == 0 ? "大腿主导 / 髋、膝" : i == 1 ? "小腿主导 / 膝、髋" : sample.legs[s].physicalAnkle ? "脚掌主导 / 踝、膝" : "小腿承载鞋底 / 髋、膝";
                        LimbImpactState.record(maid, REGIONS[s][i], targets[s], (mask & (1 << s)) != 0, s == support, joint + " · " + posture);
                    }
            }
    }

    /**
     * 只修正真正穿过支撑面的腿。坐姿沿屈膝平面向前展开，侧卧从床面托住鞋子。
     */
    boolean drawRest(EntityMaid maid, PoseStack stack, float partial) {
        if (!binding.readCurrentPose(maid, stack, partial, sample)) return false;
        boolean sleeping = maid.isSleeping();
        int sides = 0;
        next.zero();
        for (int side = 0; side < 2; side++) {
            if ((binding.availableSides() & (1 << side)) == 0) continue;
            var f = sample.legs[side];
            float lower = f.knee.distance(f.ankle), length = f.hip.distance(f.knee) + lower;
            if (!(length > .05f && length < 3 && lower > .02f)) continue;
            Vec3 sole = sample.origin.add(f.sole.x, sleeping ? 0 : f.sole.y, f.sole.z);
            var surface = CollisionLegMotion.ground(maid, sole, Vec3.ZERO, length);
            if (surface == null) continue;
            if (sleeping) {
                float top = (float) (surface.y - sample.origin.y);
                if (Math.abs(top) < .13f && supportBed(f, side, length, top)) sides |= 1 << side;
                continue;
            }
            float depth = (float) (surface.y - sole.y);
            if (!(depth > .002f && depth < length * .56f)) continue;
            float rise = depth + Math.min(depth * .25f, .022f);
            // 髋点不动，先将小腿向前展开到鞋底落在地面的位置。靠近接触边界时减小修正。
            a.set(f.knee).sub(f.hip);
            a.y = 0;
            if (a.lengthSquared() < .0001f) continue;
            a.normalize();
            float y = f.ankle.y + rise - f.knee.y;
            float forward = (float) Math.sqrt(Math.max(0, lower * lower - y * y));
            b.set(f.knee).fma(forward, a);
            b.y = f.ankle.y + rise;
            float blend = (float) com.github.JumDa5he.moreanimation.collision.SustainedForceMath.smooth(0, length * .15, depth);
            b.lerp(f.ankle, 1 - blend);
            b.y = f.ankle.y + rise;
            inverse.set(f.parent).invert();
            inverse.transformPosition(f.hip, hip);
            inverse.transformPosition(f.knee, knee);
            inverse.transformPosition(f.ankle, ankle);
            inverse.transformPosition(b, goal);
            pole.set(knee).sub(hip).normalize();
            if (!ik.solve(hip, goal, hip.distance(knee), knee.distance(ankle), pole)) continue;
            upperInverse.set(f.upper).invert();
            soleTurn.identity();
            writeJoints(f, side, next, false);
            sides |= 1 << side;
        }
        if (sides != 0) binding.paint(next, next, 1, sides, false);
        return sides != 0;
    }

    /**
     * 保留蜷睡的髋踝间距和屈膝方向。脚被托起时，膝面随腿转动，踝部抵消鞋尖的额外翻转。
     */
    private boolean supportBed(CollisionLegRig.Frame f, int side, float length, float top) {
        float depth = top - f.shoeBottom;
        if (!(depth > .002f && depth < length * .74f)) return false;
        float blend = (float) com.github.JumDa5he.moreanimation.collision.SustainedForceMath.smooth(0, length * .18, depth);
        float rise = depth + Math.min(.012f, .18f * depth);
        a.set(f.ankle).sub(f.hip);
        float flat = (float) Math.hypot(a.x, a.z);
        if (flat < .025f) return false;
        float y = a.y + rise;
        float radius = (float) Math.sqrt(Math.max(0, a.lengthSquared() - y * y));
        float ratio = Mth.lerp(blend, 1, Mth.clamp(radius / flat, .72f, 1.55f));
        b.set(f.hip).add(a.x * ratio, y, a.z * ratio);
        inverse.set(f.parent).invert();
        inverse.transformPosition(f.hip, hip);
        inverse.transformPosition(f.knee, knee);
        inverse.transformPosition(f.ankle, ankle);
        inverse.transformPosition(b, goal);
        shaft.set(ankle).sub(hip);
        a.set(goal).sub(hip);
        if (shaft.lengthSquared() < 1.e-6f || a.lengthSquared() < 1.e-6f) return false;
        pole.set(knee).sub(hip);
        q.rotationTo(shaft.normalize(), a.normalize()).transform(pole);
        float clearance = Mth.clamp(top + length * .055f - f.knee.y, 0, .28f * length);
        inverse.transformDirection(b.set(0, clearance * blend, 0));
        pole.add(b);
        if (!ik.solve(hip, goal, hip.distance(knee), knee.distance(ankle), pole)) return false;
        upperInverse.set(f.upper).invert();
        soleTurn.identity();
        writeJoints(f, side, next, false);
        return true;
    }

    /**
     * 离地后取消脚锁，沿真实髋膝踝的可达球求垂落方向，地面接近时再用鞋底探测支撑。
     */
    void drawSuspended(EntityMaid maid, SustainedForcePose hold, PoseStack stack, float partial) {
        var motion = hold.suspension;
        long now = maid.level().getGameTime();
        if (now != tick) {
            // 一帧可能跨过多个逻辑刻。短暂缺帧继续上一组关节角，镜头切回来时直接使用当前悬姿。
            boolean recent = tick != Long.MIN_VALUE && now > tick && now - tick <= 5;
            int previousMask = recent ? mask : 0;
            if (recent) prior.set(next);
            else prior.zero();
            tick = now;
            next.zero();
            mask = 0;
            support = -1;
            anchor[0] = anchor[1] = null;
            if (!binding.capture(maid, stack, partial, sample)) return;
            double yaw = Math.toRadians(com.github.JumDa5he.moreanimation.collision.CollisionContacts.bodyYaw(maid));
            float c = (float) Math.cos(yaw), s = (float) Math.sin(yaw);
            float air = motion.air(1), land = motion.landing(1);
            var drift = motion.drift(1);
            var tip = motion.trailing(1);
            float drop = Math.min(.115f, maid.getBbHeight() * .085f) * land;
            inverse.set(sample.pelvisParent).invert().transformDirection(next.pelvisShift.set(0, -drop, 0));
            next.pelvisShift.mul(-16, 16, 16);
            if (!next.pelvisShift.isFinite()) return;
            for (int side = 0; side < 2; side++) {
                if ((binding.availableSides() & (1 << side)) == 0) continue;
                var f = sample.legs[side];
                float length = f.hip.distance(f.knee) + f.knee.distance(f.ankle);
                if (!Float.isFinite(length) || length < .05f || length > 3) continue;
                float sign = side == 0 ? 1 : -1;
                float reach = (float) Mth.clamp(.949 - .053 * Math.abs(drift.y) + .021 * sign * motion.side, .86, .975);
                var kick = motion.struggle.sample(false, side == 0);
                float support = motion.holdsLeg(side == 0) ? motion.legGrip() : 0;
                if (motion.holdsLeg(side == 0)) a.set(f.ankle).sub(f.hip);
                else motion.freeLeg(a, c, s, sign, length, reach);
                if (support > 0) {
                    motion.raisedLeg(a, c, s, sign, length, support);
                    // 根据真实鞋面或腿上交点修正方向。保留膝盖外侧余量，避免快速收腿穿过髋点。
                    if (binding.materialPoint(sample, side, hold.frame.bone(), hold.frame.local(), b)
                            && hold.displacement(sample.origin, b, .42f * length, shaft)) {
                        float taut = (float) com.github.JumDa5he.moreanimation.collision.SustainedForceMath.smooth(.34, .94, motion.turn(1));
                        a.fma((.38f - .32f * taut) * support, shaft);
                    }
                    if (a.lengthSquared() > .000001f) {
                        float extension = Mth.lerp(motion.turn(1), Mth.clamp(a.length() / length, .68f, .985f), motion.extension());
                        a.normalize(length * extension);
                    }
                }
                a.add(f.hip).lerp(f.ankle, 1 - air);
                soleTurn.identity();
                inverse.set(f.parent).invert();
                if (f.physicalAnkle) {
                    inverse.transformDirection(b.set(c, 0, s)).normalize();
                    float toe = (float) (air * (.37 + .25 * tip.y + .14 * sign * motion.side + .18 * (-s * tip.x + c * tip.z)));
                    soleTurn.rotationAxis(toe * (1 - support) - .075f * support + kick.tip(), b);
                }
                shoe.set(f.sole).sub(f.ankle);
                inverse.transformDirection(shoe);
                soleTurn.transform(shoe);
                f.parent.transformDirection(shoe);
                a.add(shoe);
                Vec3 sole = sample.origin.add(a.x, a.y, a.z);
                var floorPoint = CollisionLegMotion.ground(maid, sole, Vec3.ZERO, length);
                if (floorPoint != null) {
                    double clearance = sole.y - floorPoint.y;
                    if (clearance < .075 && (clearance < 0 || land > 0 || maid.onGround()))
                        a.y = (float) (floorPoint.y - sample.origin.y);
                }
                a.y += drop;
                goal.set(a).sub(shoe);
                inverse.transformPosition(goal);
                inverse.transformPosition(f.hip, hip);
                inverse.transformPosition(f.knee, knee);
                inverse.transformPosition(f.ankle, ankle);
                upperInverse.set(f.upper).invert();
                float bend = .09f + .38f * support;
                inverse.transformDirection(pole.set(-s + bend * sign * c, .25f * support, c + bend * sign * s)).normalize();
                if (!ik.solve(hip, goal, hip.distance(knee), knee.distance(ankle), pole)) continue;
                writeJoints(f, side, next, true);
                boolean resume = (previousMask & (1 << side)) == 0 && air > .85f;
                for (int i = side * 3; i < side * 3 + 3; i++) {
                    if (resume) prior.delta[i].set(next.delta[i]);
                    else if (motion.holdsLeg(side == 0)) hold.limitJoint(prior.delta[i], next.delta[i], copy);
                }
                if (motion.holdsLeg(side == 0)) {
                    if (BoneHitDebug.enabled()) LimbImpactState.record(maid, hold.region(), sole, true, false,
                            BoneHitDebug.tr("lift_leg"));
                }
                mask |= 1 << side;
            }
        }
        if (mask != 0) binding.paint(prior, next, Mth.clamp(partial, 0, 1), mask, true);
    }

    /**
     * 双足均着地时先算髋中心在两鞋底连线上的投影；平衡站姿把重量交给未被推拉的一侧。
     */
    static int supportSide(CollisionLegRig.Sample sample, Vec3[] floor, int sides) {
        if (floor[0] == null) return floor[1] == null ? -1 : 1;
        if (floor[1] == null) return 0;
        var l = sample.legs[0];
        var r = sample.legs[1];
        double dx = r.sole.x - l.sole.x, dz = r.sole.z - l.sole.z;
        double cx = (l.hip.x + r.hip.x) * .5 - l.sole.x, cz = (l.hip.z + r.hip.z) * .5 - l.sole.z;
        double t = (cx * dx + cz * dz) / Math.max(.00001, dx * dx + dz * dz);
        if (t < .32) return 0;
        if (t > .68) return 1;
        return sides == 1 ? 1 : sides == 2 ? 0 : t > .5 ? 1 : 0;
    }

    private boolean solve(CollisionLegRig.Sample sample, int s, boolean locked, float share, CollisionLegRig.Output out) {
        var f = sample.legs[s];
        float length = f.hip.distance(f.knee) + f.knee.distance(f.ankle);
        if (!Float.isFinite(length) || length < .05f || length > 3f) return false;
        Vec3 sole = sample.origin.add(f.sole.x, f.sole.y, f.sole.z);
        a.set(force[0]).mul(.50f).fma(.82f, force[1]).add(force[2]).mul(share);
        if (a.lengthSquared() > .55f * .55f) a.normalize(.55f);
        float effort = Math.min(.55f, a.length());
        Vec3 target;
        if (locked) {
            if (anchor[s] == null || anchor[s].distanceToSqr(sole) > length * length * .045
                    || Math.abs(anchor[s].y - floor[s].y) > .035) anchor[s] = sole;
            target = anchor[s];
        } else {
            target = sole.add(length * a.x, length * (a.y + .25 * effort), length * a.z);
            if (floor[s] != null && target.y < floor[s].y)
                target = new Vec3(target.x, Math.max(sole.y < floor[s].y ? sole.y : floor[s].y, target.y), target.z);
        }
        targets[s] = target;
        inverse.set(f.parent).invert();
        inverse.transformPosition(f.hip, hip);
        inverse.transformPosition(f.knee, knee);
        inverse.transformPosition(f.ankle, ankle);
        upperInverse.set(f.upper).invert();
        // 鞋底转动的支点在真实脚踝；脚锁需要用转动后的踝底偏移反推踝目标。
        shoe.set(f.sole).sub(f.ankle);
        inverse.transformDirection(shoe);
        soleTurn.identity();
        if (f.physicalAnkle && (force[2].lengthSquared() > 1e-10f || Math.abs(twist[2]) > 1e-6f)) {
            inverse.transformDirection(a.set(force[2]));
            b.set(shoe);
            if (b.lengthSquared() > 1e-8f) {
                b.normalize().cross(a);
                float tilt = b.length();
                if (tilt > 1e-6f) soleTurn.rotationAxis(Math.min(.52f, 2.4f * tilt * share), b.div(tilt));
            }
            b.set(ankle).sub(knee);
            if (b.lengthSquared() > 1e-8f) soleTurn.rotateAxis(twist[2] * share, b.normalize());
        }
        soleTurn.transform(shoe);
        goal.set((float) (target.x - sample.origin.x), (float) (target.y - sample.origin.y), (float) (target.z - sample.origin.z));
        inverse.transformPosition(goal).sub(shoe);
        shaft.set(ankle).sub(hip);
        if (shaft.lengthSquared() < 1e-8f) return false;
        shaft.normalize();
        pole.set(knee).sub(hip);
        float upper = pole.length();
        pole.fma(-pole.dot(shaft), shaft);
        if (pole.lengthSquared() < upper * upper * .04f) {
            // 站姿关节常有几像素造型偏置。近直腿用髋局部的解剖前方，不能把向后的静态偏置放大成反折。
            a.set(0, 0, -1);
            f.rotation[0].transform(a);
            a.fma(-a.dot(shaft), shaft);
            if (a.lengthSquared() > 1e-8f) pole.set(a);
        }
        if (pole.lengthSquared() < 1e-8f) return false;
        pole.normalize();
        // 近乎伸直的底姿只向膝盖正面屈曲，大腿和小腿受力改变膝面的程度分别计算。
        inverse.transformDirection(a.set(force[0]).mul(2.0f).fma(1.1f, force[1]));
        a.fma(-a.dot(shaft), shaft);
        if (a.lengthSquared() > .36f) a.normalize().mul(.6f);
        pole.fma(share, a);
        if (!ik.solve(hip, goal, upper, knee.distance(ankle), pole)) return false;
        // 接近停下时避免解析解的微小可达边界把直腿短暂解成弯腿。
        if (!locked && goal.distanceSquared(ankle) < 1e-10f && effort < 1e-5f && Math.abs(soleTurn.w) > .999999f)
            return true;
        writeJoints(f, s, out, false);
        return true;
    }

    private void writeJoints(CollisionLegRig.Frame f, int s, CollisionLegRig.Output out, boolean suspended) {
        int i = s * 3;
        var q1 = out.delta[i];
        var q2 = out.delta[i + 1];
        var q3 = out.delta[i + 2];
        a.set(knee).sub(hip).normalize();
        b.set(ik.knee).sub(hip).normalize();
        q1.rotationTo(a, b);
        a.set(f.ankle).sub(f.knee);
        upperInverse.transformDirection(a).normalize();
        b.set(ik.ankle).sub(ik.knee);
        q.set(q1).conjugate().transform(b);
        f.parent.transformDirection(b);
        upperInverse.transformDirection(b).normalize();
        q2.rotationTo(a, b);
        q.set(q1).mul(f.rotation[0]).mul(q2).mul(f.rotation[1]).conjugate();
        q3.set(q).mul(soleTurn).mul(f.rotation[0]).mul(f.rotation[1]).normalize();
        // 三段仅接受有限局部纠正；大型翻滚或模型瞬移不会把鞋踝反折。
        limit(q1, suspended ? 1.75f : .90f);
        limit(q2, suspended ? 1.72f : 1.30f);
        limit(q3, 1.03f);
    }

    private void limit(Quaternionf delta, float angle) {
        float w = Math.min(1, Math.abs(delta.w));
        if (w >= Math.cos(angle * .5)) return;
        float factor = (float) (angle / (2 * Math.acos(w)));
        delta.set(copy.identity().slerp(delta, factor));
    }
}
