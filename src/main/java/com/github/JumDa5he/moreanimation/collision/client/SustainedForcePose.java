package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import com.github.JumDa5he.moreanimation.collision.ForceSessionFrame;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.LocalImpactProfile;
import com.github.JumDa5he.moreanimation.sack.SackFootprint;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 每个有效会话只持有一份目标。服务端决定受力与位移，本地用真实渲染骨架还原接触点。
 */
public final class SustainedForcePose {
    private static final int RELEASE_TICKS = 7;
    ForceSessionFrame frame;
    private Vec3 gripOffset;
    private long received, release = Long.MAX_VALUE, ownerTick = Long.MIN_VALUE;
    private double weight, releaseWeight;
    final GripArticulation articulation = new GripArticulation();
    final SuspensionMotion suspension;
    final GripProjection projection = new GripProjection();
    private String effectiveOwner;

    SustainedForcePose(ForceSessionFrame first, long now) {
        frame = first;
        suspension = first.pull() && first.boneId() != SackFootprint.SHELL_HIT
                ? new SuspensionMotion(first) : null;
        gripOffset = first.grip().subtract(first.root());
        received = now;
    }

    public static void accept(ForceSessionFrame next) {
        var level = Minecraft.getInstance().level;
        if (level == null || !CollisionReactionConfig.ENABLED.get()
                || !(level.getEntity(next.targetId()) instanceof EntityMaid maid)
                || !maid.getUUID().equals(next.target())) return;
        accept(maid, next);
    }

    public static void accept(EntityMaid maid, ForceSessionFrame next) {
        if (CollisionReactionConfig.ENABLED.get() && maid.level().isClientSide
                && maid.getId() == next.targetId() && maid.getUUID().equals(next.target())) {
            CollisionForceState.acceptHold(maid, next);
        }
    }

    void update(ForceSessionFrame next, long now) {
        if (!frame.sessionId().equals(next.sessionId()) || next.tick() < frame.tick()) return;
        if (next.ended()) {
            frame = next;
            if (suspension != null && drives()) suspension.release(next);
            startRelease(now);
        } else if (release == Long.MAX_VALUE) {
            frame = next;
            received = now;
        }
    }

    private void startRelease(long now) {
        if (release == Long.MAX_VALUE) {
            release = now;
            releaseWeight = weight;
        }
    }

    boolean advance(EntityMaid maid, long tick, float yaw) {
        if (release == Long.MAX_VALUE && (tick - received > Math.max(20, frame.timeoutTicks() + 6)
                || !ActivePushPullTarget.matchesStamp(maid, frame.modelStamp()))) startRelease(tick);
        if (suspension != null) suspension.step(maid, frame, yaw, drives());
        if (tick >= release && tick - release >= RELEASE_TICKS &&
                (suspension == null || !suspension.active() || tick - release > 160)) return false;
        if (tick >= release) {
            weight = releaseWeight * Math.max(0, 1 - (tick - release + 1) / (double) RELEASE_TICKS);
        } else {
            weight = Math.min(1, weight + .25);
            // 始终在与当前模型相同的实体相对空间内插值，旁观端晚加入也不从数格前追赶。
            gripOffset = gripOffset.lerp(frame.grip().subtract(frame.root()), .57);
        }
        return true;
    }

    boolean drives() {
        return release == Long.MAX_VALUE;
    }

    HitRegion region() {
        return frame.region();
    }

    double weight() {
        return weight;
    }

    boolean suspendedPose() {
        return suspension != null && suspension.active();
    }

    void grip(Vector3f out) {
        out.set((float) gripOffset.x, (float) gripOffset.y, (float) gripOffset.z);
    }

    /**
     * 最大可达距离按该骨链实际长度裁剪，单关节模型同样只在自己的转轴上响应。
     */
    boolean displacement(Vec3 entityOrigin, Vector3f materialPoint, float limit, Vector3f out) {
        if (entityOrigin == null || limit <= 0 || weight <= 0) return false;
        out.set((float) gripOffset.x - materialPoint.x, (float) gripOffset.y - materialPoint.y,
                (float) gripOffset.z - materialPoint.z);
        if (!out.isFinite()) return false;
        if (out.lengthSquared() > limit * limit) out.normalize(limit);
        out.mul((float) weight);
        return true;
    }

    /**
     * 相邻求解刻的局部增量受同一关节角速度约束，动画自身转动不计入推拉速度。
     */
    void limitJoint(Quaternionf previous, Quaternionf current, Quaternionf scratch) {
        var chain = LocalImpactProfile.of(region()).chain();
        if (chain == null) return;
        float angle = 2 * (float) Math.acos(Math.min(1, Math.abs(previous.dot(current))));
        float limit = (float) Math.toRadians(chain.speed()) * .05f;
        if (angle > limit) current.set(scratch.set(previous).slerp(current, limit / angle));
    }

    static void owner(EntityMaid maid, String text) {
        if (!BoneHitDebug.enabled()) return;
        var s = CollisionForceState.active(maid);
        if (s != null && s.hold != null) {
            s.hold.effectiveOwner = text;
            s.hold.ownerTick = maid.level().getGameTime();
        }
    }

    public static ForceSessionFrame frame(EntityMaid maid) {
        var s = CollisionForceState.active(maid);
        return s == null || s.hold == null ? null : s.hold.frame;
    }

    public static String owner(EntityMaid maid) {
        var s = CollisionForceState.active(maid);
        if (s == null || s.hold == null) return BoneHitDebug.tr("none");
        var h = s.hold;
        if (h.suspendedPose() && !h.drives()) return BoneHitDebug.tr("recovery_ik");
        if (h.suspendedPose() && h.region() == HitRegion.TAIL) return BoneHitDebug.tr("tail_ik");
        if (h.effectiveOwner != null && maid.level().getGameTime() - h.ownerTick <= 2) return h.effectiveOwner;
        return BoneHitDebug.tr(h.region().arm() || h.region().leg() ? "waiting_ik" : "body_spring");
    }

    public static boolean releasing(EntityMaid maid) {
        var s = CollisionForceState.active(maid);
        return s != null && s.hold != null && !s.hold.drives();
    }
}
