package com.github.JumDa5he.moreanimation.api;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.Entity;

import java.util.Set;

/**
 * 供其他模组在所属逻辑端的主线程只读查询。查询结果不授予写入或结束会话的权限。
 */
public final class MoreAnimationInteractionApi {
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
