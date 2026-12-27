package com.github.JumDa5he.moreanimation.api;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.collision.client.SustainedForcePose;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.Entity;

import java.util.Optional;
import java.util.Set;

/**
 * 供其他模组在所属逻辑端的主线程只读查询。查询结果不授予写入或结束会话的权限。
 */
public final class MoreAnimationInteractionApi {
    /**
     * 包含套袋与独占会话。局部推拉可和其他动作并行，请同时查询 getActiveForce。
     */
    public static boolean isExclusive(Entity entity) {
        return entity instanceof EntityMaid maid && InteractionAnimationGuard.protectedMaid(maid);
    }

    /**
     * 返回当前互动类型。没有互动会话时为 NONE，麻袋等单独的保护状态请查 isExclusive。
     */
    public static String getInteractionType(Entity entity) {
        if (!(entity instanceof EntityMaid maid)) return "NONE";
        var kind = InteractionAnimationGuard.type(maid);
        return kind == null ? "NONE" : kind.name();
    }

    /**
     * 套袋状态单独查询，避免改变旧版 getInteractionType 的枚举语义。
     */
    public static String getSackState(Entity entity) {
        return entity instanceof EntityMaid maid && maid.isAlive() && !maid.isRemoved()
                ? MaidSackState.of(maid).name() : "NONE";
    }

    /**
     * 只包含已确认且尚未松开的持续推拉和拎持。客户端以最近一次同步为准。
     */
    public static Optional<ForceStatus> getActiveForce(Entity entity) {
        if (!(entity instanceof EntityMaid maid) || !maid.isAlive() || maid.isRemoved()) return Optional.empty();
        return Optional.ofNullable(maid.level().isClientSide ? Client.status(maid) : SustainedForceSessions.status(maid));
    }

    private static final class Client {
        static ForceStatus status(EntityMaid maid) {
            var frame = SustainedForcePose.frame(maid);
            if (frame == null || frame.ended() || frame.targetId() != maid.getId()
                    || !frame.target().equals(maid.getUUID()) || SustainedForcePose.releasing(maid)) return null;
            return new ForceStatus(frame.region().name(), frame.pull(), frame.traction().carrying());
        }
    }

    /**
     * 只检查与当前互动的冲突。实际播放还要通过动作优先级、资源等检查。
     */
    public static boolean canStartBodyAction(Entity entity, String actionId) {
        return !(entity instanceof EntityMaid maid) || InteractionAnimationGuard.permitsBody(maid, actionId, 0);
    }

    public static boolean canShowExpression(Entity entity, String expression) {
        return !isExclusive(entity) || expression != null && MaidAnimationData.EXPRESSIONS.contains(expression);
    }

    /**
     * 返回互动占用的骨组名，具体到每根骨骼的遮罩由对应模型后端决定。
     */
    public static Set<String> getOwnedBoneGroups(Entity entity) {
        return entity instanceof EntityMaid maid ? InteractionAnimationGuard.ownedGroups(maid) : Set.of();
    }
}
