package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.BodyRequests;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.info.ServerCustomPackLoader;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.UUID;

/** 只处理相拥的站位与时间轴。双方的占用、同步和还原都走原有双人会话。 */
final class FearHug {
    enum Trigger { TERMINAL, OWNER_HITS }

    enum Pose {
        STAND("hug_shiver"), SIT("hug_sit"), LOOK("hug_look");

        final String interaction;
        final String a;
        final String b;
        final int ticks;

        Pose(String group) {
            interaction = group + "_maid";
            a = group + "_a";
            b = group + "_b";
            int cycle = MaidAnimationData.duration(a);
            ticks = group.equals("hug_look") ? cycle + 40 : cycle * 2;
        }

        static Pose of(String interaction) {
            for (Pose pose : values()) if (pose.interaction.equals(interaction)) return pose;
            return null;
        }
    }

    private static final int RANGE = 16;
    private final Pose pose;
    private final double gap;
    private Vec3 axis;
    private boolean reverse;
    private float yaw;
    private long nextPath;
    private int alignedTicks;
    private long started = -1;

    FearHug(Pose pose, EntityMaid first, EntityMaid second) {
        this.pose = pose;
        gap = (scale(first) + scale(second)) * 0.5 * 20.0 / 16.0;
    }

    private static double scale(EntityMaid maid) {
        // 内置酒狐模型的缩放来自各自的模型配置，服务端没有客户端的 YSM 渲染器。
        if (maid.isYsmModel()) return switch (maid.getYsmModelId()) {
            case "wine_fox/09_hailuo" -> 0.60;
            case "wine_fox/13_matured" -> 0.80;
            default -> 0.70;
        };
        return ServerCustomPackLoader.SERVER_MAID_MODELS.getInfo(maid.getModelId())
                .map(info -> (double) info.getRenderEntityScale()).orElse(0.65);
    }

    static EntityMaid nearest(EntityMaid first, Trigger trigger) {
        if (!(first.level() instanceof ServerLevel level) || !available(first)) return null;
        long now = level.getGameTime();
        return level.getEntitiesOfClass(EntityMaid.class, first.getBoundingBox().inflate(RANGE),
                other -> other != first && first.getOwnerUUID().equals(other.getOwnerUUID())
                        && first.distanceToSqr(other) <= RANGE * RANGE && available(other)
                        && (trigger == Trigger.TERMINAL || MaidReactionEvent.readyToHug(other, now)))
                .stream().min(Comparator.comparingDouble(first::distanceToSqr)).orElse(null);
    }

    private static boolean available(EntityMaid maid) {
        return freeToMove(maid) && InteractionAnimationGuard.canAcquire(maid)
                && !InteractionAnimationGuard.protectedMaid(maid) && !MaidInteractionEvent.isMovementControlled(maid)
                && MaidAnimationData.activePriority(maid) < MaidAnimationData.PRIORITY_INJURED;
    }

    private static boolean freeToMove(EntityMaid maid) {
        return maid.isTame() && maid.getOwnerUUID() != null && !maid.isLeashed() && !maid.isPassenger()
                && !maid.isVehicle() && !maid.isInWaterOrBubble() && !BrokenLegEvent.isMovementSlowed(maid)
                && !maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET);
    }

    boolean tick(EntityMaid first, EntityMaid second, UUID token, long age, long now) {
        if (!freeToMove(first) || !freeToMove(second) || !first.getOwnerUUID().equals(second.getOwnerUUID())) return false;
        if (started < 0) {
            if (age > 240) return false;
            if (alignedTicks == 0 && first.isMaidInSittingPose()) first.setInSittingPose(false);
            if (pose == Pose.STAND && second.isMaidInSittingPose()) second.setInSittingPose(false);
            MaidAnimationData.freeze(second);
            if (!approach(first, second, age)) {
                alignedTicks = 0;
                return true;
            }
            boolean seated = pose != Pose.STAND;
            yaw = (float) Math.toDegrees(Math.atan2(-axis.x, axis.z));
            if (seated) yaw += reverse ? -90 : 90;
            // 让最后一步和朝向先同步到客户端，避免两人尚未靠拢就隔空伸手。
            // 坐姿数据由本体另外发包，提前两刻落座，避免抬头第一帧仍套用站立高度。
            if (++alignedTicks == 5) {
                first.setInSittingPose(seated);
                second.setInSittingPose(seated);
            }
            if (alignedTicks <= 6) {
                hold(first, yaw);
                hold(second, seated ? yaw : yaw + 180);
                return true;
            }
            if (!BodyRequests.pair(first, reverse ? pose.b : pose.a, pose.ticks,
                    second, reverse ? pose.a : pose.b, pose.ticks, token)) return false;
            started = now;
        }
        if (now - started >= pose.ticks || !MaidAnimationData.isActive(first, reverse ? pose.b : pose.a)
                || !MaidAnimationData.isActive(second, reverse ? pose.a : pose.b)
                || second.position().subtract(first.position()).distanceToSqr(axis.scale(gap)) > 0.15 * 0.15)
            return false;
        hold(first, yaw);
        hold(second, pose == Pose.STAND ? yaw + 180 : yaw);
        return true;
    }

    private boolean approach(EntityMaid first, EntityMaid second, long age) {
        Vec3 delta = second.position().subtract(first.position());
        if (delta.horizontalDistance() > gap + 0.65 || Math.abs(delta.y) > 0.06 || !first.hasLineOfSight(second)) {
            axis = null;
            if (age >= nextPath) {
                MaidInteractionEvent.forceWalk(first, second);
                nextPath = age + 8;
            }
            return false;
        }
        MaidAnimationData.freeze(first);
        if (!first.onGround() || !second.onGround()) return false;
        if (axis == null) {
            axis = delta.horizontalDistanceSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : delta.multiply(1, 0, 1).normalize();
            reverse = false;
            // 抬头组朝向主人。按来路分配左右角色，避免为交换站位穿过对方。
            if (pose == Pose.LOOK && first.getOwner() != null) {
                Vec3 front = first.getOwner().position().subtract(second.position());
                if (front.horizontalDistanceSqr() > 0.25) {
                    Vec3 right = new Vec3(front.z, 0, -front.x).normalize();
                    reverse = right.dot(axis) < 0;
                    Vec3 preferred = reverse ? right.reverse() : right;
                    if (first.level().noCollision(first, first.getBoundingBox().move(delta.subtract(preferred.scale(gap)))))
                        axis = preferred;
                    else reverse = false;
                }
            }
        }
        // 寻路只负责走近。最后一小段按实体碰撞收步，绕不过去时不隔墙挪人。
        Vec3 step = delta.subtract(axis.scale(gap)).multiply(1, 0, 1);
        if (step.lengthSqr() > 1.0e-6) {
            first.move(MoverType.SELF, step.length() > 0.105 ? step.normalize().scale(0.105) : step);
        }
        return second.position().subtract(first.position()).distanceToSqr(axis.scale(gap)) < 1.0e-5;
    }

    private static void hold(EntityMaid maid, float yaw) {
        MaidAnimationData.freeze(maid);
        maid.setYRot(yaw);
        maid.setYBodyRot(yaw);
        maid.setYHeadRot(yaw);
        maid.setXRot(0);
    }
}
