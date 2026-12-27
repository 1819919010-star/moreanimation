package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig.*;

/**
 * 每段受力仅合并一次原版移动。碰撞结算后的位移只归属本次采样。
 */
final class RootMotion {
    private final GripImpact impact = new GripImpact();
    private Vec3 origin;
    private Vec3 baseVelocity;
    private Vec3 extraVelocity;
    private boolean lifted;
    private long lastTick = Long.MIN_VALUE;

    /**
     * 把小步加入原版移动，避免第二次移动覆盖落地标志和重力。
     */
    Vec3 apply(EntityMaid maid, Vec3 vanilla, ActiveForceSession s,
               ForceRecovery.Release release, ForceRecovery recovery) {
        if (release != null && release.landing) {
            if (release.thrown && lastTick != maid.level().getGameTime()) {
                lastTick = maid.level().getGameTime();
                origin = maid.position();
                impact.before(maid, vanilla, release.slam, false, true);
            }
            return vanilla;
        }
        long now = maid.level().getGameTime();
        if (lastTick == now) return vanilla;
        lastTick = now;
        origin = null;
        if (s != null) s.measureMotion(Vec3.ZERO);
        lifted = s != null && s.lift != null && s.lift.carrying && ForceMovement.liftAllowed(maid) && ForceMovement.canPauseNavigation(maid);
        if (lifted) {
            origin = maid.position();
            Vec3 velocity = s.lift.velocity(maid, vanilla);
            Vec3 flat = safeStep(maid, Vec3.ZERO, SustainedForceMath.horizontal(velocity), s.lift.horizontalLimit(), false);
            velocity = flat.add(0, velocity.y, 0);
            // 与原版移动共用同一速度和碰撞结算；松手时不清零，也不重复叠加水平余速。
            impact.before(maid, velocity, s.lift.slamming(), s.lift.swinging(), false);
            maid.setDeltaMovement(velocity);
            // 移动中的视角每刻都在更新，及时通知原版追踪器，避免在转弯处累积多个插值周期的迟滞。
            if (velocity.horizontalDistanceSqr() > .0025 || Math.abs(velocity.y) > .075) maid.hasImpulse = true;
            return velocity;
        }
        if (!ForceMovement.rootAllowed(maid)) {
            if (release != null) recovery.finishGlide(maid, release);
            return vanilla;
        }
        Vec3 command = s != null ? s.rootCommand : (release.velocity = release.velocity.scale(.60));
        Vec3 extra = safeStep(maid, vanilla, command, MAX_ROOT_SPEED.get(), release != null);
        if (extra.horizontalDistanceSqr() < .00000001) {
            if (release != null) recovery.finishGlide(maid, release);
            return vanilla;
        }
        origin = maid.position();
        this.baseVelocity = vanilla;
        this.extraVelocity = extra;
        return vanilla.add(extra);
    }

    /**
     * 空中采样碰撞后的三轴位移，地面仅计入本次拖动增加的水平部分。
     */
    void measure(EntityMaid maid, ActiveForceSession s, ForceRecovery.Release release, ForceRecovery recovery) {
        if (origin == null || lastTick != maid.level().getGameTime()) return;
        Vec3 actual = maid.position().subtract(origin);
        origin = null;
        if (release != null && release.landing) {
            if (impact.after(maid, actual) || maid.onGround()) release.thrown = false;
            return;
        }
        if (lifted && s != null) {
            // 支点带着女仆下降的行程由玩家承重。松手后的第一刻起重新按原版累计真实自由落体。
            if (s.lift.load > .72 && !s.lift.waiting()) maid.resetFallDistance();
            s.measureMotion(actual);
            s.displacement += actual.horizontalDistance();
            impact.after(maid, actual);
            return;
        }
        Vec3 added = new Vec3(share(actual.x, baseVelocity.x, extraVelocity.x), 0, share(actual.z, baseVelocity.z, extraVelocity.z));
        if (s != null) {
            s.measureMotion(added);
            s.displacement += added.horizontalDistance();
        } else if (added.horizontalDistanceSqr() < .000002) {
            // 地面余速耗尽只结束滑动，保留此前从床上拎起的清醒时间。
            recovery.finishGlide(maid, release);
        }
    }

    private static double share(double actual, double base, double extra) {
        double sign = Math.signum(extra);
        return sign * Math.max(0, Math.min(Math.abs(extra), Math.min(sign * actual, sign * (actual - base))));
    }

    static Vec3 safeStep(EntityMaid maid, Vec3 vanilla, Vec3 command, double maxStep) {
        return safeStep(maid, vanilla, command, Math.min(maxStep, MAX_ROOT_SPEED.get()), true);
    }

    static Vec3 safeStep(EntityMaid maid, Vec3 vanilla, Vec3 command, double maxStep, boolean requireLanding) {
        Vec3 step = SustainedForceMath.limit(command, maxStep);
        double length = step.horizontalDistance();
        if (length < .0001) return Vec3.ZERO;
        AABB box = maid.getBoundingBox();
        Vec3 base = SustainedForceMath.horizontal(vanilla);
        Vec3 center = box.getCenter().add(base);
        double clear = length;
        // 原版实体通常允许互挤；额外位移须在碰到生物前止步，并允许已接触的对象沿分离方向退开。
        for (Entity other : maid.level().getEntities(maid, box.expandTowards(base.add(step)).inflate(.001),
                e -> e.isAlive() && !e.noPhysics && !e.isSpectator() && (e instanceof LivingEntity || e.canBeCollidedWith()))) {
            AABB obstacle = other.getBoundingBox().inflate(box.getXsize() * .5, box.getYsize() * .5, box.getZsize() * .5);
            if (center.y <= obstacle.minY + 1.e-7 || center.y >= obstacle.maxY - 1.e-7) continue;
            if (obstacle.inflate(1.e-7).contains(center)) {
                // 原版射线不返回从最大边界向内的交点；贴身时直接判断是否进一步深入。
                if (depth(center.add(step), obstacle) > Math.max(0, depth(center, obstacle)) + 1.e-8) return Vec3.ZERO;
            } else {
                var hit = obstacle.clip(center, center.add(step));
                if (hit.isPresent()) clear = Math.min(clear, Math.max(0, center.distanceTo(hit.get()) - .001));
            }
        }
        if (clear < .0001) return Vec3.ZERO;
        step = step.scale(clear / length);
        // 长按可以走出边缘，重力和落地都交给本次原版移动。疾跑撞击与松手余速保留原有护栏。
        if (!requireLanding) return step;
        AABB below = box.move(base.add(step));
        below = new AABB(below.minX, below.minY - .55, below.minZ, below.maxX, below.minY + .001, below.maxZ);
        if (!maid.level().getBlockCollisions(maid, below).iterator().hasNext()) return Vec3.ZERO;
        return step;
    }

    private static double depth(Vec3 p, AABB box) {
        return Math.min(Math.min(p.x - box.minX, box.maxX - p.x), Math.min(p.z - box.minZ, box.maxZ - p.z));
    }

}
