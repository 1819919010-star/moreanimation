package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.GameLostAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.ConfirmedMaidDeathEvent;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 只接收既有物品动作的成功通知，三个计数互不影响，不强引用实体或世界。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class ItemInteractionMoodEvent {
    private record MaidKey(ResourceKey<Level> dimension, UUID uuid) {
    }

    private static final class State {
        final int entityId;
        final WeakReference<EntityMaid> entity;
        final UUID owner;
        int footLaunchCount;
        int buttKickCount;
        int handPushOverCount;
        String pendingAnger;
        long questionEndsAt = -1;

        State(EntityMaid maid, Player player) {
            entityId = maid.getId();
            entity = new WeakReference<>(maid);
            owner = player.getUUID();
        }

        void cancelPending() {
            pendingAnger = null;
            questionEndsAt = -1;
        }
    }

    private static final Map<MaidKey, State> STATES = new HashMap<>();

    private ItemInteractionMoodEvent() {
    }

    private static MaidKey key(EntityMaid maid) {
        return new MaidKey(maid.level().dimension(), maid.getUUID());
    }

    private static State success(EntityMaid maid, Player owner) {
        if (!(maid.level() instanceof ServerLevel) || !maid.isAlive() || maid.isRemoved()
                || !owner.isAlive() || owner.isSpectator() || owner.level() != maid.level()
                || !owner.getUUID().equals(maid.getOwnerUUID())) return null;
        MaidKey key = key(maid);
        State state = STATES.get(key);
        if (state == null || state.entityId != maid.getId() || state.entity.get() != maid
                || !state.owner.equals(owner.getUUID())) {
            state = new State(maid, owner);
            STATES.put(key, state);
        }
        return state;
    }

    public static void footLaunched(EntityMaid maid, Player owner) {
        State state = success(maid, owner);
        if (state == null) return;
        if (++state.footLaunchCount >= 3) {
            state.footLaunchCount -= 3;
            if (state.pendingAnger == null) state.pendingAnger = MoodVisualController.chooseAutomaticAnger(maid);
        }
    }

    public static void buttKicked(EntityMaid maid, Player owner) {
        State state = success(maid, owner);
        if (state == null) return;
        if (++state.buttKickCount >= 5) {
            state.buttKickCount -= 5;
            if (state.pendingAnger == null) state.pendingAnger = MoodVisualController.chooseAutomaticAnger(maid);
        }
    }

    public static void handPushed(EntityMaid maid, Player owner) {
        // 原玩法允许的每次成功推倒都有问号，只有主人操作进入累计计数。
        MoodVisualController.handPushed(maid);
        State state = success(maid, owner);
        if (state == null) return;
        if (++state.handPushOverCount >= 4) {
            state.handPushOverCount -= 4;
            // 绑定本次第四次问号的自然期限，后续新问号不延长已经等待的这一轮。
            if (state.questionEndsAt < 0)
                state.questionEndsAt = maid.level().getGameTime() + MoodVisualState.QUESTION_DURATION;
        }
    }

    /**
     * 主动停止不当作自然播完；保留三个累计数和无关的踢击反应。
     */
    public static void cancelPendingQuestion(EntityMaid maid) {
        State state = STATES.get(key(maid));
        if (state != null && state.entity.get() == maid) state.questionEndsAt = -1;
    }

    /**
     * 复用已有女仆逻辑循环，仅检查已经发生过物品动作的女仆。
     */
    public static void serverTick(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel)) return;
        MaidKey key = key(maid);
        State state = STATES.get(key);
        if (state == null || state.entity.get() != maid) return;
        if (!maid.isAlive() || maid.isRemoved() || state.entityId != maid.getId()
                || !state.owner.equals(maid.getOwnerUUID())) {
            STATES.remove(key);
            return;
        }
        if (state.pendingAnger == null && state.questionEndsAt < 0) return;
        if (mustCancelPending(maid)) {
            state.cancelPending();
            return;
        }
        // 临时表情在受伤优先级身体动作中会被既有系统清理，等原反应结束再提交。
        if (state.pendingAnger != null) {
            if (MaidAnimationData.requestEventExpression(maid, state.pendingAnger, "ITEM_ANGER"))
                state.pendingAnger = null;
        } else if (state.questionEndsAt >= 0 && maid.level().getGameTime() >= state.questionEndsAt
                && expressionAllowed(maid, "wuyu")) {
            state.questionEndsAt = -1;
            beginExpression(maid, "wuyu");
        }
    }

    private static boolean mustCancelPending(EntityMaid maid) {
        return maid.isSleeping() || maid.getTarget() != null
                || maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                || BrokenLegEvent.isMovementSlowed(maid) || maid.isPassenger()
                || InteractionAnimationGuard.protectedMaid(maid)
                || MaidAnimationData.isTailInteractionActive(maid) || MaidAnimationData.isFaceInteractionActive(maid)
                || StandingHandEvent.controls(maid) || GroomingSession.controls(maid)
                || MaidInteractionEvent.isMovementControlled(maid)
                || HugAnimationEvent.isHandHoldConflict(maid) || GameLostAnimation.isRestrained(maid)
                || MaidAnimationData.activePriority(maid) >= MaidAnimationData.PRIORITY_DEATH;
    }

    private static boolean expressionAllowed(EntityMaid maid, String expression) {
        if (maid.hurtTime > 0 || maid.animationId != 0 || maid.isUsingItem() || maid.swinging
                || MaidAmbientReactionEvent.isFearPlaying(maid)
                || MaidAnimationData.activePriority(maid) > MaidAnimationData.PRIORITY_RANDOM
                || !maid.getPersistentData().getString("moreanimation_expression").isEmpty()
                || !CryingEvent.expression(maid).isEmpty()) return false;
        String current = MaidAnimationData.effectiveExpression(maid);
        return current.isEmpty() || expression.equals(current);
    }

    private static void beginExpression(EntityMaid maid, String expression) {
        // 同一表情已经有效时满足本次请求，不重复重启；特效由原表情来源绑定负责。
        if (!expression.equals(MaidAnimationData.effectiveExpression(maid)))
            MaidAnimationData.temporaryExpression(maid, expression);
    }

    private static void clear(EntityMaid maid) {
        MaidKey key = key(maid);
        State state = STATES.get(key);
        if (state != null && state.entity.get() == maid) STATES.remove(key);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid)
            clear(maid);
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        clear(event.maid());
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level)
            STATES.keySet().removeIf(key -> key.dimension().equals(level.dimension()));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!event.getEntity().level().isClientSide())
            STATES.values().removeIf(state -> state.owner.equals(event.getEntity().getUUID()));
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        STATES.clear();
    }
}
