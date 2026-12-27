package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.collision.SprintStagger;
import com.github.JumDa5he.moreanimation.collision.SustainedForceMath;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * 只根据同步的实体位置推进换脚，每个承重脚在世界坐标保存自己的落脚点。
 */
final class FootTravel {
    final UUID session;
    final long start;
    private float stride;
    final int first;
    private final Vec3[] foot = new Vec3[2], from = new Vec3[2], to = new Vec3[2];
    private final Vec3[] relative = new Vec3[2], target = new Vec3[2];
    private final float[] yaw = new float[2];
    private final int[] phaseAtFoot = {-1, -1};
    private final Vec3 origin;
    private Vec3 previous, direction;
    private double distance, lastDistance, acknowledged, lastAck, observedDistance, stepStart, speed;
    private int stepIndex;
    private long lastUpdate, lastMoved, release = Long.MIN_VALUE;
    private float weight;

    FootTravel(CollisionImpactPacket hit) {
        var world = hit.inBasis(0);
        direction = new Vec3(-world.right(), 0, world.forward()).normalize();
        first = firstFoot(hit.right(), hit.entityId());
        origin = previous = hit.travelOrigin();
        session = null;
        start = lastUpdate = lastMoved = hit.tick();
        stride = hit.stride();
    }

    FootTravel(EntityMaid maid, long tick, UUID session, Vec3 motion, double distance, double lateral) {
        this.session = session;
        start = lastMoved = lastUpdate = tick;
        direction = new Vec3(motion.x, 0, motion.z).normalize();
        first = firstFoot(lateral, maid.getId());
        speed = motion.horizontalDistance();
        stride = stepLength(maid);
        acknowledged = lastAck = distance;
        origin = previous = maid.position();
    }

    private static int firstFoot(double right, int id) {
        return Math.abs(right) > .12 ? (right > 0 ? 1 : 0) : id & 1;
    }

    private float stepLength(EntityMaid maid) {
        return Mth.clamp(maid.getBbHeight() * (float) (.126 + Math.min(.06, speed * .75)), .135f, .28f);
    }

    void sync(long now, Vec3 movement, double total) {
        if (total >= acknowledged) {
            if (movement.horizontalDistanceSqr() > .000001 && total > acknowledged)
                direction = new Vec3(movement.x, 0, movement.z).normalize();
            acknowledged = total;
        }
        lastUpdate = now;
    }

    void tick(EntityMaid maid, long tick) {
        if (session != null && !SustainedForceMath.supported(maid)) {
            weight = 0;
            release = tick - 5;
            return;
        }
        if (release != Long.MIN_VALUE) {
            weight = Math.max(0, 1 - (tick - release) / 5f);
            return;
        }
        Vec3 pos = maid.position();
        Vec3 delta = pos.subtract(previous);
        lastDistance = distance;
        if (pos.distanceToSqr(previous) > .80 * .80 || !CollisionLegMotion.standing(maid)) {
            weight = 0;
            release = tick - 5;
            return;
        }
        if (session == null) {
            distance = Mth.clamp(Math.max(distance, pos.subtract(origin).dot(direction)), 0, 2 * stride);
        } else {
            // 位置插值可能落后于施力快照；只承认两者共同支持的实际位移。
            double advance = delta.horizontalDistance();
            observedDistance += advance;
            distance = Math.min(observedDistance, Math.max(0, acknowledged - lastAck));
            if (advance > .001 && distance > lastDistance)
                direction = new Vec3(delta.x / advance, 0, delta.z / advance);
            speed = Mth.lerp(.28, speed, advance);
            // 只在换脚时按实际速度调整下一步长度，当前阶段不随网络速度波动回退。
            while (distance - stepStart >= stride) {
                stepStart += stride;
                stepIndex++;
                stride = stepLength(maid);
            }
        }
        previous = pos;
        if (distance - lastDistance > .001) lastMoved = tick;
        weight = (float) Math.min(1, (tick - start + 1) / 2.0);
        boolean stopped = session == null ? tick > start + 2 * SprintStagger.STEP_TICKS + 5 || tick - start > 6 && tick - lastMoved > 4
                : tick - lastUpdate > 4 || tick - lastMoved > 6;
        if (stopped) release = tick;
    }

    boolean finished() {
        return release != Long.MIN_VALUE && weight <= 0;
    }

    float weight() {
        return weight;
    }

    int phase() {
        return session == null ? Math.min(1, (int) (distance / stride)) : stepIndex;
    }

    int swing() {
        return first ^ (phase() & 1);
    }

    double distance() {
        return distance;
    }

    boolean releasing() {
        return release != Long.MIN_VALUE;
    }

    Vec3 lastTarget(int side) {
        return target[side];
    }

    Vec3 target(EntityMaid maid, int side, Vec3 base, float boneLength, Vec3 modelOrigin) {
        int phase = phase(), swing = first ^ (phase & 1);
        double t = Mth.clamp((distance - (session == null ? phase * stride : stepStart)) / stride, 0, 1);
        // 从离屏恢复或首次收到同步时，以当前脚下为起点，不追赶镜头外已走过的路径。
        if (foot[side] == null || session != null && phase - phaseAtFoot[side] > 1) {
            Vec3 travelled = previous.subtract(origin);
            Vec3 estimate = session == null ? base.subtract(travelled.x, 0, travelled.z) : base;
            Vec3 surface = CollisionLegMotion.ground(maid, estimate, Vec3.ZERO, boneLength);
            foot[side] = surface != null ? surface : base;
            to[side] = null;
            relative[side] = base.subtract(modelOrigin).multiply(1, 0, 1);
            yaw[side] = maid.yBodyRot;
        }
        if (phaseAtFoot[side] != phase) {
            if (to[side] != null) foot[side] = to[side];
            from[side] = foot[side];
            if (side == swing) {
                Vec3 offset = direction.scale((phase == 0 ? 1 : 2) * stride);
                if (session != null) {
                    // 从当前重心预测落脚点，转弯时不把上一条直线的误差带到后续各步。
                    Vec3 neutral = relative[side].yRot((yaw[side] - maid.yBodyRot) * Mth.DEG_TO_RAD);
                    Vec3 predicted = previous.add(neutral).add(direction.scale(stride * (1 - t)));
                    offset = predicted.subtract(from[side]).multiply(1, 0, 1);
                }
                Vec3 end = CollisionLegMotion.ground(maid, from[side], offset, boneLength);
                // 靠墙或台阶缩步；没有受托表面时继续用现有支撑点。
                if (end == null) end = CollisionLegMotion.ground(maid, from[side], offset.scale(.5), boneLength);
                to[side] = end == null ? from[side] : end;
            } else to[side] = from[side];
            phaseAtFoot[side] = phase;
        }
        if (side != swing) return target[side] = from[side];
        double lift = Math.min(.115, Math.min(boneLength * .18, from[side].distanceTo(to[side]) * .41));
        return target[side] = from[side].lerp(to[side], t * t * (3 - 2 * t)).add(0, lift * Math.sin(Math.PI * t) * weight, 0);
    }
}
