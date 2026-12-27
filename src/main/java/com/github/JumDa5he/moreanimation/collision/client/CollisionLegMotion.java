package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.Locale;

/**
 * 一只女仆的补偿步。碰撞包、地面采样、时间和输出均隶属已有的受力会话。
 */
public final class CollisionLegMotion {
    private static final float MAX_EXISTING_GAIT = .43f;
    private static final int WAIT_TICKS = 6, HOLD_TICKS = 3, RELEASE_TICKS = 7;
    private CollisionImpactPacket impact;
    private FootTravel travel;
    private java.util.UUID lastSession;
    private double lastReportedDistance;
    private CollisionImpactPacket.Grade grade = CollisionImpactPacket.Grade.LIGHT;
    private float lastImpactStrength;
    private float supportStrength;
    private CollisionLegRig rig;
    private RegionalLegResponse regional;
    private Work work;
    private long eventTick, lastTick = Long.MIN_VALUE, started = Long.MIN_VALUE, leaving = Long.MIN_VALUE;
    private int swing, flight;
    private boolean planted, hadSolution, active;
    private double supportRight, supportForward;
    private String reason = "未请求";

    private static final class WorldPose {
        final Vector3d[] joints = {new Vector3d(), new Vector3d(), new Vector3d(), new Vector3d()};
        float drop, weight;

        void set(WorldPose b) {
            for (int i = 0; i < 4; i++) joints[i].set(b.joints[i]);
            drop = b.drop;
            weight = b.weight;
        }
    }

    /**
     * 大型工作区仅在需要真实脚链时创建，六个局部转动在各帧之间复用。
     */
    private static final class Work {
        final CollisionLegRig.Sample sample = new CollisionLegRig.Sample();

        final CollisionLegRig.Output rendered = new CollisionLegRig.Output(), exit = new CollisionLegRig.Output(), rest = new CollisionLegRig.Output();
        final WorldPose priorWorld = new WorldPose(), world = new WorldPose();
        final Matrix4f inverse = new Matrix4f(), upperInverse = new Matrix4f();
        final Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), goal = new Vector3f(), pole = new Vector3f();
        final Vector3f from = new Vector3f(), to = new Vector3f(), v = new Vector3f();
        final Quaternionf q1 = new Quaternionf(), q2 = new Quaternionf(), q = new Quaternionf(), baseParent = new Quaternionf();
        final TwoBoneStepIk ik = new TwoBoneStepIk();
        final Vec3[] start = {Vec3.ZERO, Vec3.ZERO}, floor = {Vec3.ZERO, Vec3.ZERO}, target = {Vec3.ZERO, Vec3.ZERO};
        final Vector3d location = new Vector3d();
        Vec3 startEntity = Vec3.ZERO;
        long solved = Long.MIN_VALUE;
        float initialYaw;
        float length, lift, drop, error;
    }

    public void impact(CollisionImpactPacket hit, double threshold) {
        impact(hit, threshold, 1);
    }

    void impact(CollisionImpactPacket hit, double threshold, double supportShare) {
        float strength = (float) (hit.strength() * supportShare);
        lastImpactStrength = hit.strength();
        grade = hit.grade();
        if (strength < threshold) return;
        if (hit.travelOrigin() != null && hit.grade() == CollisionImpactPacket.Grade.SPRINT && hit.stride() > .12f && hit.stride() < .5f) {
            stop("接受疾跑冲击");
            impact = hit;
            eventTick = hit.tick();
            travel = new FootTravel(hit);
            active = true;
            started = eventTick;
            reason = "疾跑交替落脚";
            return;
        }
        if (active) return;
        supportStrength = strength;
        impact = hit;
        eventTick = hit.tick();
        started = leaving = Long.MIN_VALUE;
        active = true;
        planted = false;
        hadSolution = false;
        reason = "等待腿链与重心";
    }

    void sustainMotion(EntityMaid maid, long tick, double right, double forward, Vec3 motion, double distance, java.util.UUID session) {
        boolean moved = !session.equals(lastSession) || distance - lastReportedDistance > .001;
        lastReportedDistance = distance;
        lastSession = session;
        if (travel != null && session.equals(travel.session) && !travel.releasing()) {
            travel.sync(tick, motion, distance);
            return;
        }
        if (!standing(maid) || !moved || motion.horizontalDistanceSqr() < .00000625) return;
        stop("新的持续承重步");
        grade = CollisionImpactPacket.Grade.LIGHT;
        travel = new FootTravel(maid, tick, session, motion, distance, right);
        active = true;
        eventTick = started = tick;
        reason = "持续推拉移步";
    }

    boolean travelStep() {
        return travel != null;
    }

    FootTravel travelPose() {
        return travel;
    }

    public Vec3 footTarget(int side) {
        return travel == null ? null : travel.lastTarget(side);
    }

    public boolean active() {
        return active;
    }

    public double supportRight() {
        return supportRight;
    }

    public double supportForward() {
        return supportForward;
    }

    static boolean standing(EntityMaid m) {
        return m.onGround() && m.isAlive() && !m.isRemoved() && !m.isSleeping() && !m.isPassenger()
                && !m.isOrderedToSit() && !m.isMaidInSittingPose() && !m.isInSittingPose()
                && !m.isInWater() && !m.isInLava() && !m.onClimbable()
                && InteractionAnimationGuard.type(m) != InteractionAnimationGuard.Kind.GROOMING;
    }

    public void tick(EntityMaid maid, long now, double roll, double pitch, double rollSpeed, double pitchSpeed) {
        if (!active || now == lastTick) return;
        lastTick = now;
        if (!standing(maid)) {
            stop("缺少站立支撑或互动占用");
            return;
        }
        if (travel != null) {
            travel.tick(maid, now);
            if (travel.finished()) stop("已完成移步");
            return;
        }
        if (leaving != Long.MIN_VALUE) {
            supportRight *= .5;
            supportForward *= .5;
            if (now - leaving >= 4) stop("已平滑归还步态");
            return;
        }
        if (started == Long.MIN_VALUE && now - eventTick > WAIT_TICKS) {
            stop("未取得当前模型可用基底");
            return;
        }
        if (started == Long.MIN_VALUE && now - eventTick <= 1 && maid.walkAnimation.speed() > MAX_EXISTING_GAIT) {
            stop("已有主动步态");
            return;
        }
        if (work == null || work.sample.tick == Long.MIN_VALUE) return;
        if (now - work.sample.tick > 3) {
            stop("腿链采样已过期");
            return;
        }
        if (started == Long.MIN_VALUE) {
            if (now <= eventTick) return;
            if (!plan(maid, roll, pitch, rollSpeed, pitchSpeed)) return;
            // 低帧率或观察者晚收到包时，仍以同一个服务端碰撞刻对齐迈步相位。
            started = eventTick + 1;
        }
        int age = (int) Math.max(0, now - started);
        if (age > flight + HOLD_TICKS + RELEASE_TICKS) {
            stop("已落脚并归还腿部");
            return;
        }
        // 原版挤开少许时继续世界锁脚；主动走远或大幅转身时让原步态在数刻内接回。
        var w = work;
        double distance = maid.position().subtract(w.startEntity).horizontalDistance();
        double yaw = Math.abs(Mth.wrapDegrees(maid.yBodyRot - w.initialYaw));
        if ((distance > .38 * w.length + .08 && maid.walkAnimation.speed() > .40f) || (yaw > 42 && distance > .12 * w.length)) {
            depart("主动离开支撑区", now);
            return;
        }
        if (age == flight) {
            for (var goal : w.floor) {
                Vec3 surface = ground(maid, goal, Vec3.ZERO, w.length);
                if (surface == null || Math.abs(surface.y - goal.y) > .035) {
                    depart("着地前支撑面已经变化", now);
                    return;
                }
            }
        }
        double support = Math.toRadians(5 + 2 * supportStrength) * smooth(Math.min(1, age / 2f))
                * (1 - smooth(Mth.clamp((age - flight) / (float) HOLD_TICKS, 0, 1)));
        supportRight = impact.right() * support;
        supportForward = impact.forward() * support;
    }

    public void draw(EntityMaid maid, CollisionLegRig binding, PoseStack stack, float partial) {
        if (binding == null || stack == null || !StandingHandRenderSpace.worldPass()) return;
        var state = CollisionForceState.active(maid);
        if (state != null && state.hold != null && state.hold.suspendedPose() && state.hold.suspension.legResponse() && !maid.isSleeping()
                && !maid.isInSittingPose() && !maid.isPassenger()) {
            if (regional == null || regional.binding != binding) regional = new RegionalLegResponse(binding);
            regional.drawSuspended(maid, state.hold, stack, partial);
            return;
        }
        if (active && binding.availableSides() == 3) {
            if (travel != null) drawTravel(maid, binding, stack, partial);
            else drawStep(maid, binding, stack, partial);
        }
        int sides = state == null || state.limbs == null ? 0 : RegionalLegResponse.activeSides(state.limbs) & binding.availableSides();
        if (sides == 0) {
            regional = null;
            return;
        }
        if (active && hadSolution) {
            if (BoneHitDebug.enabled())
                RegionalLegResponse.reportStep(maid, state.limbs, work.target, swing);
            regional = null;
            return;
        }
        if (regional == null || regional.binding != binding) regional = new RegionalLegResponse(binding);
        regional.draw(maid, state.limbs, sides, stack, partial);
    }

    private void drawTravel(EntityMaid maid, CollisionLegRig binding, PoseStack stack, float partial) {
        if (rig != null && rig != binding) {
            stop("模型已切换");
            return;
        }
        rig = binding;
        if (work == null) work = new Work();
        var w = work;
        var sample = w.sample;
        if (!binding.readCurrentPose(maid, stack, partial, sample)) return;
        long now = maid.level().getGameTime();
        if (w.solved != now) {
            w.priorWorld.set(w.world);
            for (int side = 0; side < 2; side++) {
                var f = sample.legs[side];
                float length = f.hip.distance(f.knee) + f.knee.distance(f.ankle);
                if (length < .15f || length > 3) return;
                w.length = length;
                w.target[side] = travel.target(maid, side, world(sample, f.sole), length, sample.origin);
            }
            w.drop = 0;
            for (int side = 0; side < 2; side++) {
                var f = sample.legs[side];
                var goal = relativeTarget(w.target[side], sample, f, w.goal);
                float max = f.hip.distance(f.knee) + f.knee.distance(f.ankle);
                double across = Math.hypot(goal.x - f.hip.x, goal.z - f.hip.z);
                float down = (float) (f.hip.y - goal.y - Math.sqrt(Math.max(0, max * max - across * across)));
                w.drop = Math.max(w.drop, down);
            }
            w.drop = Mth.clamp(w.drop + .012f * w.length, 0, .13f * w.length) * travel.weight();
            w.world.drop = w.drop;
            w.world.weight = travel.weight();
            w.error = 0;
            if (!solveLeg(0, w.world.weight) || !solveLeg(1, w.world.weight)) return;
            if (!hadSolution) w.priorWorld.set(w.world);
            hadSolution = true;
            w.solved = now;
            swing = travel.swing();
        }
        project(w, Mth.clamp(partial, 0, 1));
        binding.paint(w.rendered, w.rendered, 1);
    }

    private void drawStep(EntityMaid maid, CollisionLegRig binding, PoseStack stack, float partial) {
        // 附加绘制可以只提供上身；它没有腿链可解，也不能取消主模型仍在进行的补偿步。
        if (!active || binding == null || stack == null || !StandingHandRenderSpace.worldPass()) return;
        if (rig != null && binding != rig) {
            stop("模型已切换");
            return;
        }
        if (!standing(maid)) return;
        rig = binding;
        if (work == null) work = new Work();
        var w = work;
        long tick = maid.level().getGameTime();
        if (w.sample.tick != tick) {
            if (!binding.capture(maid, stack, partial, w.sample)) {
                stop("腿骨或骨盆通道占用、缩放无效");
                return;
            }
            w.sample.tick = tick;
        } else if (hadSolution && !binding.readCurrentPose(maid, stack, partial, w.sample)) {
            stop("模型基底无效");
            return;
        }
        if (started == Long.MIN_VALUE) return;
        float t = Mth.clamp(partial, 0, 1);
        if (leaving != Long.MIN_VALUE) {
            if (hadSolution) binding.paint(w.exit, w.rest, smooth(Mth.clamp((lastTick - leaving + t) / 4f, 0, 1)));
            return;
        }
        // 只在该逻辑刻第一次拿到最终基底时解一次。渲染帧插值世界关节，再转换到本帧父空间。
        if (w.solved != lastTick) {
            boolean first = !hadSolution;
            w.priorWorld.set(w.world);
            update(maid, (int) (lastTick - started));
            if (!active) return;
            if (leaving != Long.MIN_VALUE) {
                binding.paint(w.exit, w.rest, smooth(t / 4f));
                return;
            }
            if (first) w.priorWorld.set(w.world);
            w.solved = lastTick;
        }
        if (hadSolution) {
            project(w, t);
            binding.paint(w.rendered, w.rendered, 1);
        }
    }

    private void depart(String why, long now) {
        if (!hadSolution) {
            stop(why);
            return;
        }
        reason = why + "，归还原步态";
        leaving = now;
        work.exit.set(work.rendered);
    }

    private void stop(String why) {
        reason = why;
        active = false;
        impact = null;
        travel = null;
        rig = null;
        hadSolution = false;
        supportRight = supportForward = 0;
        work = null;
    }

    private boolean plan(EntityMaid maid, double roll, double pitch, double rollSpeed, double pitchSpeed) {
        var w = work;
        var sample = w.sample;
        for (int s = 0; s < 2; s++) w.start[s] = world(sample, sample.legs[s].sole);
        var left = sample.legs[0];
        var right = sample.legs[1];
        float length = (left.hip.distance(left.knee) + left.knee.distance(left.ankle) + right.hip.distance(right.knee) + right.knee.distance(right.ankle)) * .5f;
        if (length < .17f || length > 2.7f) {
            stop("腿长超出范围");
            return false;
        }
        Vec3 centre = w.start[0].add(w.start[1]).scale(.5);
        Vec3 cross = new Vec3(right.hip.x - left.hip.x, 0, right.hip.z - left.hip.z);
        if (cross.lengthSqr() < .0001) {
            stop("左右髋方向无效");
            return false;
        }
        cross = cross.normalize();
        // 所有落脚均沿发力瞬间的世界方向，当前左右髋只决定先用哪只脚承重。
        var hitWorld = impact.inBasis(0);
        Vec3 direction = new Vec3(-hitWorld.right(), 0, hitWorld.forward()).normalize();
        double lateral = direction.dot(cross);
        Vec3 hip = world(sample, left.hip).add(world(sample, right.hip)).scale(.5);
        double height = Math.max(length * .6, hip.y - centre.y);
        // 用身体转角及当前角速度看向约两刻后的重心，同时保留接触冲量带来的水平速度分量。
        double predicted = Math.min(.72, Math.hypot(roll + .085 * rollSpeed, pitch + .085 * pitchSpeed));
        Vec3 predictedCentre = new Vec3(hip.x, centre.y, hip.z).add(direction.scale(height * (.30 * Math.sin(predicted) + .11 * supportStrength)));
        Vec3 line = w.start[1].subtract(w.start[0]).multiply(1, 0, 1);
        Vec3 delta = predictedCentre.subtract(w.start[0]).multiply(1, 0, 1);
        double projection = Mth.clamp(delta.dot(line) / Math.max(1e-6, line.lengthSqr()), 0, 1);
        double excess = delta.subtract(line.scale(projection)).length() - length * .037;
        if (excess <= 0) {
            if (lastTick - eventTick >= 3) stop("预测重心仍在双脚支撑区内");
            return false;
        }
        swing = lateral > .08f ? 1 : lateral < -.08f ? 0 : (w.start[1].subtract(w.start[0]).dot(direction) >= 0 ? 1 : 0);
        w.length = length;
        flight = Math.round(7 + 3 * supportStrength);
        w.startEntity = maid.position();
        w.initialYaw = maid.yBodyRot;
        double stride = length * Mth.clamp(.10 + .14 * supportStrength + .38 * excess / length, .12, .32);
        w.lift = (float) (stride * .48);
        for (int s = 0; s < 2; s++) {
            Vec3 start = w.start[s];
            Vec3 landed = ground(maid, start, s == swing ? direction.scale(stride) : Vec3.ZERO, length);
            if (landed == null) {
                stop("目标落脚点没有安全表面");
                return false;
            }
            w.floor[s] = landed;
        }
        reason = "抬脚";
        return true;
    }

    static Vec3 ground(EntityMaid maid, Vec3 start, Vec3 offset, float length) {
        Vec3 xz = start.add(offset);
        double rise = Mth.clamp(.55 * length, .21, .60), fall = Mth.clamp(.45 * length, .17, .42);
        var level = maid.level();
        if (!level.isLoaded(BlockPos.containing(xz))) return null;
        var hit = level.clip(new ClipContext(xz.add(0, rise, 0), xz.add(0, -fall, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, maid));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP) return null;
        var point = hit.getLocation();
        var below = level.getBlockState(hit.getBlockPos());
        var above = level.getBlockState(BlockPos.containing(point.add(0, .018, 0)));
        if (!above.getFluidState().isEmpty() || !below.getFluidState().isEmpty() || bad(below) || bad(above))
            return null;
        double radius = Mth.clamp(length * .055, .022, .10);
        var clearance = new AABB(point.x - radius, point.y + .007, point.z - radius, point.x + radius, point.y + radius * 2, point.z + radius);
        return level.getBlockCollisions(maid, clearance).iterator().hasNext() ? null : point.add(0, .004, 0);
    }

    private static boolean bad(net.minecraft.world.level.block.state.BlockState s) {
        return s.is(Blocks.CACTUS) || s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.POWDER_SNOW)
                || s.is(Blocks.POINTED_DRIPSTONE) || s.is(Blocks.SWEET_BERRY_BUSH)
                || ((s.is(Blocks.CAMPFIRE) || s.is(Blocks.SOUL_CAMPFIRE)) && s.getValue(net.minecraft.world.level.block.CampfireBlock.LIT));
    }

    private static Vec3 world(CollisionLegRig.Sample sample, Vector3f v) {
        return sample.origin.add(v.x, v.y, v.z);
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    private void update(EntityMaid maid, int age) {
        var w = work;
        var sample = w.sample;
        w.error = 0;
        float t = Math.min(1, age / (float) flight);
        float release = Mth.clamp((age - flight - HOLD_TICKS) / (float) RELEASE_TICKS, 0, 1);
        if (age >= flight) reason = release == 0 ? "落脚支撑" : "归还原步态";
        if (release >= 1) {
            w.world.weight = 0;
            w.world.drop = 0;
            hadSolution = true;
            return;
        }
        float weight = smooth(Math.min(1, age / 2f)) * (1 - smooth(release));
        for (int s = 0; s < 2; s++) {
            Vec3 base = world(sample, sample.legs[s].sole);
            if (base.distanceToSqr(w.start[s]) > Math.pow(w.length * 1.0 + .20, 2)) {
                depart("实体已离开原支撑区", lastTick);
                return;
            }
            Vec3 target = w.floor[s];
            if (s == swing && t < 1)
                target = w.start[s].lerp(target, smooth(t)).add(0, w.lift * Math.sin(Math.PI * t), 0);
            if (release > 0) {
                double remaining = target.subtract(base).horizontalDistance();
                target = target.lerp(base, smooth(release));
                if (s == swing && remaining > .025)
                    target = target.add(0, Math.min(.045, remaining * .28) * Math.sin(Math.PI * release), 0);
            }
            w.target[s] = target;
        }
        // 直腿向外迈时稍微屈身，两髋和上身一同随共有骨盆下移，不拉伸小腿。
        float drop = 0;
        for (int s = 0; s < 2; s++) {
            var leg = sample.legs[s];
            var q = relativeTarget(w.target[s], sample, leg, w.goal);
            float available = leg.hip.distance(leg.knee) + leg.knee.distance(leg.ankle);
            double horizontal = Math.hypot(q.x - leg.hip.x, q.z - leg.hip.z);
            double reachableY = Math.sqrt(Math.max(0, available * available - horizontal * horizontal));
            drop = Math.max(drop, (float) (leg.hip.y - q.y - reachableY));
        }
        w.drop = Mth.clamp(drop + .014f * w.length * weight, 0, .065f * w.length);
        w.world.drop = w.drop;
        w.world.weight = weight;

        for (int s = 0; s < 2; s++) {
            if (!solveLeg(s, weight)) {
                depart("两骨求解超过可达范围", lastTick);
                return;
            }
        }
        if (age >= flight && w.error < .025 * w.length) planted = true;
        hadSolution = true;
    }

    private static Vector3f relativeTarget(Vec3 world, CollisionLegRig.Sample sample, CollisionLegRig.Frame frame, Vector3f out) {
        return out.set((float) (world.x - sample.origin.x), (float) (world.y - sample.origin.y), (float) (world.z - sample.origin.z)).add(frame.ankle).sub(frame.sole);
    }

    private boolean solveLeg(int side, float weight) {
        var w = work;
        var frame = w.sample.legs[side];
        w.inverse.set(frame.parent).invert();
        w.inverse.transformPosition(frame.hip, w.a);
        w.inverse.transformPosition(frame.knee, w.b);
        w.inverse.transformPosition(frame.ankle, w.c);
        relativeTarget(w.target[side], w.sample, frame, w.goal).y += w.drop;
        w.inverse.transformPosition(w.goal);
        // 膝向角色正前（模型负 Z）屈曲。参考向量在父空间内随髋的基础朝向变化。
        w.pole.set(0, 0, -1);
        frame.rotation[0].transform(w.pole);
        if (!w.ik.solve(w.a, w.goal, w.a.distance(w.b), w.b.distance(w.c), w.pole)) return false;
        writeWorld(w.world.joints[2 * side], w.ik.knee, w, frame);
        writeWorld(w.world.joints[2 * side + 1], w.ik.ankle, w, frame);
        float error = w.goal.distance(w.ik.ankle);
        w.error = Math.max(w.error, error);
        return Float.isFinite(error) && error <= .21f * (w.a.distance(w.b) + w.b.distance(w.c));
    }

    private static void writeWorld(Vector3d result, Vector3f local, Work w, CollisionLegRig.Frame f) {
        f.parent.transformPosition(local, w.v);
        var o = w.sample.origin;
        result.set(o.x + w.v.x, o.y + w.v.y - w.drop, o.z + w.v.z);
    }

    private static void readJoint(Work w, int i, float t, float drop, Vector3f out) {
        w.location.set(w.priorWorld.joints[i]).lerp(w.world.joints[i], t);
        var o = w.sample.origin;
        out.set((float) (w.location.x - o.x), (float) (w.location.y - o.y) + drop, (float) (w.location.z - o.z));
        w.inverse.transformPosition(out);
    }

    private static void project(Work w, float t) {
        float weight = Mth.lerp(t, w.priorWorld.weight, w.world.weight);
        float drop = Mth.lerp(t, w.priorWorld.drop, w.world.drop);
        var out = w.rendered;
        if (weight <= .00001f && drop <= .00001f) {
            out.zero();
            return;
        }
        w.inverse.set(w.sample.pelvisParent).invert().transformDirection(out.pelvisShift.set(0, -drop, 0));
        out.pelvisShift.mul(-16, 16, 16);
        for (int side = 0; side < 2; side++) {
            int i = side * 3;
            var f = w.sample.legs[side];
            w.inverse.set(f.parent).invert();
            w.inverse.transformPosition(f.hip, w.a);
            w.inverse.transformPosition(f.knee, w.b);
            readJoint(w, side * 2, t, drop, w.to);
            w.from.set(w.b).sub(w.a);
            float upper = w.from.length();
            w.from.div(upper);
            w.to.sub(w.a);
            if (w.to.lengthSquared() < 1e-8) {
                out.zero();
                return;
            }
            w.to.normalize();
            w.q1.rotationTo(w.from, w.to);
            // 用当前帧原腿长取得真实膝位置，将插值得到的世界踝目标转入此膝的父空间。
            w.b.set(w.a).fma(upper, w.to);
            readJoint(w, side * 2 + 1, t, drop, w.to);
            w.to.sub(w.b);
            if (w.to.lengthSquared() < 1e-8) {
                out.zero();
                return;
            }
            w.from.set(f.ankle).sub(f.knee);
            w.upperInverse.set(f.upper).invert().transformDirection(w.from).normalize();
            w.q.set(w.q1).conjugate().transform(w.to);
            f.parent.transformDirection(w.to);
            w.upperInverse.transformDirection(w.to).normalize();
            w.q2.rotationTo(w.from, w.to);
            out.delta[i].set(w.q1);
            out.delta[i + 1].set(w.q2);
            w.q.set(w.q1).mul(f.rotation[0]).mul(w.q2).mul(f.rotation[1]);
            w.baseParent.set(f.rotation[0]).mul(f.rotation[1]);
            out.delta[i + 2].set(w.q).conjugate().mul(w.baseParent).normalize();
            if (weight < 1) for (int k = i; k < i + 3; k++) {
                w.q.identity().slerp(out.delta[k], weight);
                out.delta[k].set(w.q);
            }
        }
    }

    public String debug() {
        if (travel != null)
            return String.format(Locale.ROOT, "脚步 %s %.2f / %s 第%d步 摆动%s 承重%s %.3f格", grade, lastImpactStrength, reason, travel.phase() + 1,
                    travel.swing() == 0 ? "左" : "右", travel.swing() == 0 ? "右" : "左", travel.distance());
        if (work == null || started == Long.MIN_VALUE)
            return String.format(Locale.ROOT, "脚步 %s %.2f %s", grade, lastImpactStrength, reason);
        Vec3 goal = work.floor[swing];
        return String.format(Locale.ROOT, "脚步#%d " + grade + " %.2f %s 支撑%s 摆动%s 地面=%s 已解=%s 目标(%.3f,%.3f,%.3f) 可达误差%.4f",
                impact == null ? 0 : impact.sequence(), lastImpactStrength, reason, swing == 0 ? "右" : "左", swing == 0 ? "左" : "右", planted ? "已落脚" : "已测", hadSolution,
                goal.x, goal.y, goal.z, work.error);
    }
}
