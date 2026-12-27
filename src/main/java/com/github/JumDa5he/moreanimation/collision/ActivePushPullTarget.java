package com.github.JumDa5he.moreanimation.collision;

import com.github.JumDa5he.moreanimation.compat.animation.CutePatchGrab;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import javax.annotation.Nullable;

public final class ActivePushPullTarget {
    private static final int MAX_AGE = 12, MAX_LEAD = 5;
    private static final double ENVELOPE_MARGIN = 1.5;
    private static final String[] HEAD = {"Head", "head", "Head2", "mHead"};
    private static final String[] CHEST = {"UpBody", "UpperBody", "Chest", "chest", "Body", "body"};
    private static final String[] WAIST = {"DownBody", "LowerBody", "Hips", "Hip", "Pelvis", "Waist", "waist",
            "AllBody", "Root", "root", "Body", "body", "hips", "pelvis", "lowerBody"};
    private static final String[] LEFT_ARM = {"LeftArm", "armLeft"}, RIGHT_ARM = {"RightArm", "armRight"};
    private static final String[] LEFT_FOREARM = {"LeftForeArm", "LeftLowerArm", "foreArmLeft", "armLeft"};
    private static final String[] RIGHT_FOREARM = {"RightForeArm", "RightLowerArm", "foreArmRight", "armRight"};
    private static final String[] LEFT_HAND = {"LeftHand", "handLeft", "LeftForeArm", "LeftLowerArm", "foreArmLeft", "armLeft",
            "LeftWrist", "WristLeft", "LeftHandLocator"};
    private static final String[] RIGHT_HAND = {"RightHand", "handRight", "RightForeArm", "RightLowerArm", "foreArmRight", "armRight",
            "RightWrist", "WristRight", "RightHandLocator"};
    private static final String[] LEFT_THIGH = {"LeftLeg", "LeftThigh", "legLeft"}, RIGHT_THIGH = {"RightLeg", "RightThigh", "legRight"};
    private static final String[] LEFT_SHIN = {"LeftLowerLeg", "LeftShin", "lowerLegLeft", "legLeft", "LeftLeg"};
    private static final String[] RIGHT_SHIN = {"RightLowerLeg", "RightShin", "lowerLegRight", "legRight", "RightLeg"};
    private static final String[] LEFT_FOOT = {"LeftFoot", "footLeft", "LeftLowerLeg", "LeftShin", "lowerLegLeft", "legLeft", "LeftLeg",
            "LeftShoe", "LeftFoot_Default", "LeftFoot_Defaut", "LeftFootH2"};
    private static final String[] RIGHT_FOOT = {"RightFoot", "footRight", "RightLowerLeg", "RightShin", "lowerLegRight", "legRight", "RightLeg",
            "RightShoe", "RightFoot_Default", "RightFoot_Defaut", "RightFootH2"};

    private ActivePushPullTarget() {
    }

    /**
     * 抓取时量出的承重关节到材质点的折线长度，仅供服务端估算收紧行程。
     */
    public record Span(Vec3 base, float length) {
        public static final Span NONE = new Span(Vec3.ZERO, 0);
    }

    /**
     * 两个偏移以实体原点为中心、沿世界轴表示。局部坐标由命中骨骼的坐标系表示。
     */
    public record Claim(HitRegion region, int boneId, Vec3 offset, Vec3 pivotOffset, Vec3 local,
                        long snapshotTick, int modelStamp, double rayDistance, String appendageBone) {
        public Claim(HitRegion region, int boneId, Vec3 offset, Vec3 pivotOffset, Vec3 local,
                     long snapshotTick, int modelStamp, double rayDistance) {
            this(region, boneId, offset, pivotOffset, local, snapshotTick, modelStamp, rayDistance, "");
        }
    }

    private static String[] bones(HitRegion region) {
        return switch (region) {
            case HEAD -> HEAD;
            case CHEST -> CHEST;
            case WAIST -> WAIST;
            case LEFT_UPPER_ARM -> LEFT_ARM;
            case RIGHT_UPPER_ARM -> RIGHT_ARM;
            case LEFT_FOREARM -> LEFT_FOREARM;
            case RIGHT_FOREARM -> RIGHT_FOREARM;
            case LEFT_HAND -> LEFT_HAND;
            case RIGHT_HAND -> RIGHT_HAND;
            case LEFT_THIGH -> LEFT_THIGH;
            case RIGHT_THIGH -> RIGHT_THIGH;
            case LEFT_SHIN -> LEFT_SHIN;
            case RIGHT_SHIN -> RIGHT_SHIN;
            case LEFT_FOOT -> LEFT_FOOT;
            case RIGHT_FOOT -> RIGHT_FOOT;
            case EAR_LEFT, EAR_RIGHT, TAIL -> throw new IllegalArgumentException("耳尾按实际骨名匹配");
        };
    }

    public static int boneId(HitRegion region, String name) {
        if (region.appendage()) return name != null && !name.isBlank() && name.length() <= 48
                && AppendageNames.valid(region, name) ? 0 : -1;
        String[] bones = bones(region);
        for (int i = 0; i < bones.length; i++) if (bones[i].equals(name)) return i;
        return -1;
    }

    // 换装可以只在客户端拼装模型。跨端只绑定当前实体与形态，部位、骨名、射线和时效仍逐项校验。
    public static int interactionStamp(EntityMaid maid) {
        int target = 31 * maid.getUUID().hashCode() + maid.getId();
        return 31 * target + com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData.formMode(maid);
    }

    public static boolean matchesStamp(EntityMaid maid, int stamp) {
        // 兼容按原接口提交模型标记的调用方。
        return stamp == interactionStamp(maid) || stamp == modelStamp(maid);
    }

    // 单端的位置历史、按下快照和活动会话仍区分真实换模，不能用上一套骨架的交点开启新会话。
    public static int modelStamp(EntityMaid maid) {
        int stamp = 31 + Boolean.hashCode(maid.isYsmModel());
        stamp = 31 * stamp + Objects.hashCode(maid.getModelId());
        stamp = 31 * stamp + Objects.hashCode(maid.getYsmModelId());
        stamp = 31 * stamp + com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData.formMode(maid);
        return 31 * stamp + Objects.hashCode(maid.getYsmModelTexture());
    }

    /** 在做射线求交前排除不可能开始推拉的玩家，服务端仍独立验证全部条件。 */
    public static boolean canStart(Player player) {
        return CollisionReactionConfig.ENABLED.get() && CollisionReactionConfig.ACTIVE_ENABLED.get()
                && player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isSleeping()
                && player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty();
    }

    public static boolean allowed(Player player, EntityMaid maid) {
        return canStart(player) && player.level() == maid.level() && !CollisionReactionGuard.blocked(maid)
                && !maid.isInvisible() && maid.isPickable()
                && !CutePatchGrab.active(maid) && !CutePatchGrab.holding(player)
                && (maid.isOwnedBy(player) || (com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid).active()
                && !maid.isTame() && com.github.JumDa5he.moreanimation.sack.SackConfig.ALLOW_WILD.get()));
    }

    @Nullable
    public static CollisionImpactPacket.ManualContact verify(ServerPlayer player, EntityMaid maid, Claim hit, boolean pull) {
        if (hit != null && hit.boneId == com.github.JumDa5he.moreanimation.sack.SackFootprint.SHELL_HIT) {
            long now = player.level().getGameTime();
            if (hit.region != HitRegion.CHEST || !allowed(player, maid) || !matchesStamp(maid, hit.modelStamp)
                    || hit.snapshotTick < now - MAX_AGE || hit.snapshotTick > now + MAX_LEAD) return null;
            // 外壳由服务端自己求交，忽略包内的坐标、力度和支点。
            var shell = com.github.JumDa5he.moreanimation.sack.SackFootprint.pick(player, 1, CollisionReactionConfig.ACTIVE_DISTANCE.get());
            if (shell == null || shell.maid() != maid) return null;
            return new CollisionImpactPacket.ManualContact(pull ? ForceSource.MANUAL_PULL : ForceSource.MANUAL_PUSH,
                    player.getUUID(), shell.point(), HitRegion.CHEST, "Chest", shell.pivot(), Vec3.ZERO, now);
        }
        return allowed(player, maid) ? verifyPoint(player, maid, hit, pull, CollisionReactionConfig.ACTIVE_DISTANCE.get()) : null;
    }

    public static boolean tailInSight(ServerPlayer player, EntityMaid maid, Claim hit) {
        return hit != null && hit.region == HitRegion.TAIL && verifyPoint(player, maid, hit, false, 3) != null;
    }

    private static CollisionImpactPacket.ManualContact verifyPoint(ServerPlayer player, EntityMaid maid, Claim hit,
                                                                   boolean pull, double reach) {
        long now = player.level().getGameTime();
        if (!current(hit, now, interactionStamp(maid)) && !current(hit, now, modelStamp(maid))) return null;
        if (hit.region.appendage() && com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid).active()) return null;
        String name = hit.region.appendage() ? hit.appendageBone : bones(hit.region)[hit.boneId];
        Vec3 currentOrigin = maid.position();
        Vec3 currentEye = player.getEyePosition(), view = SustainedForceMath.aim(player);
        if (!Double.isFinite(hit.rayDistance) || hit.rayDistance <= 0 || hit.rayDistance > reach + 1e-5
                || !finite(hit.offset) || hit.offset.lengthSqr() > 16) return null;
        Vec3 ray = view.scale(hit.rayDistance);
        Vec3 origin = CollisionContacts.manualOrigin(maid, currentEye.add(ray).subtract(hit.offset), hit.snapshotTick, modelStamp(maid));
        Vec3 eye = currentEye;
        if (pull && !player.isPassenger() && (!player.onGround() || player.getAbilities().flying)) {
            // 准星取自渲染帧。只在服务端记录的这一段真实移动上还原当时的视点，仍按原射程和骨骼包络校验。
            eye = SustainedForceMath.pressEye(ForcePressCapture.previousEye(player, currentEye), currentEye,
                    origin.add(hit.offset).subtract(ray));
        }
        Vec3 aimed = eye.add(ray);
        AABB recordedBox = maid.getBoundingBox().move(origin.subtract(currentOrigin));
        if (!credible(recordedBox, origin, eye, view, reach, hit)) return null;
        Vec3 recordedPoint = origin.add(hit.offset), point = currentOrigin.add(hit.offset);
        if (eye.distanceToSqr(currentEye) > .0001) {
            double sessionReach = CollisionReactionConfig.SESSION_DISTANCE.get();
            if (currentEye.distanceToSqr(point) > sessionReach * sessionReach || obstructed(player, currentEye, point))
                return null;
        }
        if (Math.abs(eye.distanceTo(recordedPoint) - hit.rayDistance) > .13
                || eye.distanceToSqr(point) > reach * reach + 1e-5 || point.subtract(eye).dot(view) <= 0
                || obstructed(player, eye, recordedPoint)
                || (recordedPoint.distanceToSqr(aimed) > .0004 && obstructed(player, eye, aimed))) return null;
        // 只补偿已记录的实体平移。移动后同一接触点仍要够得着，且过去、现在和两点间都无遮挡。
        if (recordedPoint.distanceToSqr(point) > 1e-10
                && (obstructed(player, eye, point) || obstructed(player, recordedPoint, point))) return null;
        return new CollisionImpactPacket.ManualContact(pull ? ForceSource.MANUAL_PULL : ForceSource.MANUAL_PUSH,
                player.getUUID(), recordedPoint, hit.region, name, origin.add(hit.pivotOffset), hit.local,
                hit.snapshotTick, 0, hit.region.appendage() ? hit.boneId : 0);
    }

    static boolean current(Claim hit, long now, int modelStamp) {
        return hit != null && hit.region != null && hit.modelStamp == modelStamp
                && hit.snapshotTick >= now - MAX_AGE && hit.snapshotTick <= now + MAX_LEAD
                && hit.boneId >= 0 && (hit.region.appendage()
                ? hit.boneId <= 2 && boneId(hit.region, hit.appendageBone) >= 0
                : hit.boneId < bones(hit.region).length);
    }

    /**
     * 服务端使用有限包络和射线校验客户端快照；不会把实体盒表面当成骨骼表面。
     */
    static boolean credible(AABB box, Vec3 origin, Vec3 eye, Vec3 view, double reach, Claim hit) {
        if (!finite(hit.offset) || !finite(hit.pivotOffset) || !finite(hit.local) || !finite(origin)
                || !finite(eye) || !finite(view) || !Double.isFinite(reach) || reach <= 0) return false;
        if (hit.offset.lengthSqr() > 16 || hit.pivotOffset.lengthSqr() > 16 || hit.local.lengthSqr() > 2.25)
            return false;
        Vec3 point = origin.add(hit.offset), pivot = origin.add(hit.pivotOffset);
        AABB envelope = box.inflate(ENVELOPE_MARGIN);
        if (envelope.distanceToSqr(eye) > reach * reach || envelope.distanceToSqr(point) > 0
                || envelope.distanceToSqr(pivot) > 0) return false;
        double leverLimit = Math.min(1.65, Math.max(.80, box.getYsize() * .70 + .20));
        if (point.distanceToSqr(pivot) > leverLimit * leverLimit) return false;
        Vec3 ray = point.subtract(eye);
        double depth = ray.dot(view);
        if (depth <= 0 || ray.lengthSqr() > reach * reach + 1e-5) return false;
        // 只为客户端插值、网络位置差和朝向量化预留少量横向误差。
        double tolerance = .045 + .026 * Math.min(depth, 3);
        return ray.subtract(view.scale(depth)).lengthSqr() <= tolerance * tolerance;
    }

    static boolean obstructed(Player player, Vec3 eye, Vec3 end) {
        var block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (block.getType() != HitResult.Type.MISS) return true;
        AABB search = new AABB(eye, end).inflate(1e-6);
        for (Entity e : player.level().getEntities(player, search, e -> e.isPickable() && !e.isSpectator()
                && !(e instanceof EntityMaid))) {
            AABB box = e.getBoundingBox();
            if (box.distanceToSqr(eye) == 0 || box.clip(eye, end).isPresent()) return true;
        }
        return false;
    }

    static boolean finite(Vec3 v) {
        return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}
