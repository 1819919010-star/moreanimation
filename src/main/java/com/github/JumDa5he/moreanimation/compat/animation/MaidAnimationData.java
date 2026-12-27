package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.network.ExpressionSyncPacket;
import com.github.JumDa5he.moreanimation.config.MoreAnimationConfig;
import com.github.JumDa5he.moreanimation.mixin.MobAttackTargetAccessor;
import com.github.tartaricacid.touhoulittlemaid.api.task.IAttackTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;

import java.util.List;
import java.util.Map;

public final class MaidAnimationData {
    public static final String TAIL_INTERACTION_ACTIVE = "moreanimation_tail_drag_active";
    public static final String FACE_INTERACTION_ACTIVE = "moreanimation_face_interaction_active";
    private static final String INJURED_AUTO = "moreanimation_injured_auto";
    private static final String INJURED_AUTO_SET = "moreanimation_injured_auto_set";
    private static final String FOX_FORM = "moreanimation_fox_form";
    private static final String FOX_FORM_SET = "moreanimation_fox_form_set";
    private static final String AUTO_PET = "moreanimation_auto_pet";
    private static final String AUTO_PET_SET = "moreanimation_auto_pet_set";
    private static final String AUTO_HUG = "moreanimation_auto_hug";
    private static final String AUTO_HUG_SET = "moreanimation_auto_hug_set";
    private static final String RANDOM_SLEEP_POSE = "moreanimation_random_sleep_pose";
    private static final String RANDOM_SLEEP_POSE_SET = "moreanimation_random_sleep_pose_set";
    private static final String FORM_MODE = "moreanimation_form_mode";
    public static final String AUTO_INTERACTION_COOLDOWN = "moreanimation_auto_interaction_cooldown";

    public static final int FORM_AUTO = 0;
    public static final int FORM_HUMAN = 1;
    public static final int FORM_FOX = 2;

    public static final int TEMP_EXPRESSION_TICKS = 200;
    public static final int PRIORITY_RANDOM = 10;
    public static final int PRIORITY_MANUAL = 20;
    public static final int PRIORITY_BEG = 25;
    public static final int PRIORITY_WATER_SHAKE = 30;
    public static final int PRIORITY_INJURED = 50;
    public static final int PRIORITY_INTERACTION = 40;
    public static final int PRIORITY_KICK_BUTT = 60;
    public static final int PRIORITY_KICK_LAUNCH = 70;
    public static final int PRIORITY_DEATH = 100;

    public static final List<String> EXPRESSIONS = ActionCatalog.EXPRESSIONS;
    public static final Map<String, List<String>> ACTIONS = ActionCatalog.POOLS;

    private MaidAnimationData() {
    }

    public static boolean isParallelAction(String action) {
        return ActionCatalog.has(action, ActionCatalog.Trait.PARALLEL);
    }

    public static boolean isLoopingAction(EntityMaid maid, String action) {
        return !("game_lost2".equals(action) && FaceInteractionEvent.feedbackActive(maid)) && isLoopingAction(action);
    }

    public static boolean isLoopingAction(String action) {
        return ActionCatalog.has(action, ActionCatalog.Trait.LOOP);
    }

    public static List<String> enabledActions(EntityMaid maid, String category) {
        return ActionPreferences.enabled(maid, category);
    }

    public static boolean isEnabled(EntityMaid maid, String category, String action) {
        return ActionPreferences.enabled(maid, category, action);
    }

    public static void setEnabled(EntityMaid maid, String category, String action, boolean enabled) {
        ActionPreferences.set(maid, category, action, enabled);
    }

    public static boolean injuredAuto(EntityMaid maid) {
        CompoundTag data = maid.getPersistentData();
        return !data.getBoolean(INJURED_AUTO_SET) || data.getBoolean(INJURED_AUTO);
    }

    public static void setInjuredAuto(EntityMaid maid, boolean enabled) {
        maid.getPersistentData().putBoolean(INJURED_AUTO_SET, true);
        maid.getPersistentData().putBoolean(INJURED_AUTO, enabled);
    }

    public static boolean foxFormEnabled(EntityMaid maid) {
        if (!maid.level().isClientSide()) return MoreAnimationConfig.isWinefoxLowHealthFoxEnabled();
        CompoundTag data = maid.getPersistentData();
        return data.getBoolean(FOX_FORM_SET)
                ? data.getBoolean(FOX_FORM) : MoreAnimationConfig.isWinefoxLowHealthFoxEnabled();
    }

    public static void setFoxFormEnabledLocal(EntityMaid maid, boolean enabled) {
        maid.getPersistentData().putBoolean(FOX_FORM_SET, true);
        maid.getPersistentData().putBoolean(FOX_FORM, enabled);
    }

    public static boolean autoPet(EntityMaid maid) {
        CompoundTag data = maid.getPersistentData();
        return data.getBoolean(AUTO_PET_SET)
                ? data.getBoolean(AUTO_PET) : MoreAnimationConfig.isAutoPetDefaultEnabled();
    }

    public static void setAutoPet(EntityMaid maid, boolean enabled) {
        maid.getPersistentData().putBoolean(AUTO_PET_SET, true);
        maid.getPersistentData().putBoolean(AUTO_PET, enabled);
    }

    public static boolean autoHug(EntityMaid maid) {
        CompoundTag data = maid.getPersistentData();
        return data.getBoolean(AUTO_HUG_SET)
                ? data.getBoolean(AUTO_HUG) : MoreAnimationConfig.isAutoHugDefaultEnabled();
    }

    public static void setAutoHug(EntityMaid maid, boolean enabled) {
        maid.getPersistentData().putBoolean(AUTO_HUG_SET, true);
        maid.getPersistentData().putBoolean(AUTO_HUG, enabled);
    }

    public static boolean randomSleepPose(EntityMaid maid) {
        CompoundTag data = maid.getPersistentData();
        return !data.getBoolean(RANDOM_SLEEP_POSE_SET) || data.getBoolean(RANDOM_SLEEP_POSE);
    }

    public static void setRandomSleepPose(EntityMaid maid, boolean enabled) {
        maid.getPersistentData().putBoolean(RANDOM_SLEEP_POSE_SET, true);
        maid.getPersistentData().putBoolean(RANDOM_SLEEP_POSE, enabled);
    }

    public static int formMode(EntityMaid maid) {
        int mode = maid.getPersistentData().getInt(FORM_MODE);
        return mode >= FORM_AUTO && mode <= FORM_FOX ? mode : FORM_AUTO;
    }

    public static void setFormMode(EntityMaid maid, int mode) {
        maid.getPersistentData().putInt(FORM_MODE, clampFormMode(mode));
    }

    public static void setFormModeLocal(EntityMaid maid, int mode) {
        setFormMode(maid, mode);
    }

    public static boolean shouldForceHuman(EntityMaid maid) {
        int mode = formMode(maid);
        return mode == FORM_HUMAN || (mode == FORM_AUTO && !foxFormEnabled(maid));
    }

    public static boolean shouldForceFox(EntityMaid maid) {
        return formMode(maid) == FORM_FOX;
    }

    private static int clampFormMode(int mode) {
        return Math.max(FORM_AUTO, Math.min(FORM_FOX, mode));
    }

    public static final String LIFT_EXPRESSION = "LIFT";

    public record ExpressionFrame(String expression, String source, long start, int duration) {
        boolean live(long now) {
            return duration <= 0 || now < start + duration;
        }
    }

    public static void forget(EntityMaid maid) {
        BodyPlayback.forget(maid);
        ExpressionChannel.forget(maid);
    }

    public static void clearExpressionPlaybackCaches() {
        ExpressionChannel.clearServer();
    }

    public static void clearClientExpressionPlayback() {
        ExpressionChannel.clearClient();
    }

    public static boolean start(EntityMaid maid, String action, int duration, int priority, boolean lockMovement) {
        return requestBody(maid, action, duration, priority, lockMovement);
    }

    /**
     * 内部动作发布与公开兼容入口共用准入检查。
     */
    public static boolean requestBody(EntityMaid maid, String action, int duration, int priority, boolean lockMovement) {
        return BodyRequests.submit(maid, new BodyRequests.Request(action, duration, priority, lockMovement, BodyPlayback.Origin.EVENT));
    }

    public static void clientStart(EntityMaid maid, String action, int duration, int priority, boolean lockMovement) {
        acceptBody(maid, action, duration, priority, lockMovement);
    }

    public static void acceptBody(EntityMaid maid, String action, int duration, int priority, boolean lockMovement) {
        BodyPlayback.Origin origin = action.startsWith("death_") ? BodyPlayback.Origin.DEATH : BodyPlayback.Origin.EVENT;
        BodyPlayback.receive(maid, new BodyPlayback.Frame(action, maid.level().getGameTime(), duration, priority,
                lockMovement, origin, InteractionAnimationGuard.session(maid)));
    }

    public static void clientStartAt(EntityMaid maid, String action, long since, int duration, int priority) {
        if (!InteractionAnimationGuard.permitsBody(maid, action, priority)) return;
        BodyPlayback.receive(maid, new BodyPlayback.Frame(action, since, duration, priority, false,
                BodyPlayback.Origin.EVENT, InteractionAnimationGuard.session(maid)));
    }

    public static void stop(EntityMaid maid) {
        boolean existed = BodyPlayback.present(maid);
        clearLocal(maid);
        if (existed && !maid.level().isClientSide) {
            BodyPlayback.publish(maid);
        }
    }

    public static void clearLocal(EntityMaid maid) {
        BodyPlayback.clear(maid);
    }

    public static boolean isActive(EntityMaid maid) {
        return BodyPlayback.current(maid) != null;
    }

    public static boolean isActive(EntityMaid maid, String action) {
        var frame = BodyPlayback.current(maid);
        return frame != null && frame.action().equals(action);
    }

    public static String activeAction(EntityMaid maid) {
        var frame = BodyPlayback.current(maid);
        return frame == null ? "" : frame.action();
    }

    public static long activeStart(EntityMaid maid) {
        var frame = BodyPlayback.current(maid);
        return frame == null ? Long.MIN_VALUE : frame.start();
    }

    public static int activePriority(EntityMaid maid) {
        var frame = BodyPlayback.current(maid);
        return frame == null ? Integer.MIN_VALUE : frame.priority();
    }

    public static void clearOrphanedInteraction(EntityMaid maid) {
        if (!BodyPlayback.present(maid)) BodyPlayback.clear(maid);
    }

    public static boolean isTailInteractionActive(EntityMaid maid) {
        return InteractionAnimationGuard.type(maid) == InteractionAnimationGuard.Kind.TAIL;
    }

    public static boolean isFaceInteractionActive(EntityMaid maid) {
        return InteractionAnimationGuard.type(maid) == InteractionAnimationGuard.Kind.FACE;
    }

    public static String effectiveExpression(EntityMaid maid) {
        return ExpressionChannel.effectiveExpression(maid);
    }

    public static boolean isSosadLogicallyActive(EntityMaid maid) {
        return ExpressionChannel.isSosadLogicallyActive(maid);
    }

    public static boolean isExpressionLogicallyActive(EntityMaid maid, String expression) {
        return ExpressionChannel.isExpressionLogicallyActive(maid, expression);
    }

    public static boolean isOneShotExpression(String expression) {
        return ExpressionChannel.isOneShotExpression(expression);
    }

    public static int expressionDuration(String expression) {
        return ExpressionChannel.expressionDuration(expression);
    }

    public static boolean requestEventExpression(EntityMaid maid, String expression, String source) {
        return ExpressionChannel.requestEventExpression(maid, expression, source);
    }

    public static void setManualExpression(EntityMaid maid, String expression) {
        ExpressionChannel.setManualExpression(maid, expression);
    }

    public static void clearCryingExpression(EntityMaid maid) {
        ExpressionChannel.clearCryingExpression(maid);
    }

    public static void setExpressionLocal(EntityMaid maid, String expression) {
        ExpressionChannel.setExpressionLocal(maid, expression);
    }

    public static void setExpressionLocal(EntityMaid maid, String expression, String source, long start, int duration) {
        ExpressionChannel.setExpressionLocal(maid, expression, source, start, duration);
    }

    public static long expressionStart(EntityMaid maid) {
        return ExpressionChannel.expressionStart(maid);
    }

    public static boolean eventExpressionOverridesDaily(EntityMaid maid) {
        return ExpressionChannel.eventExpressionOverridesDaily(maid);
    }

    public static ExpressionSyncPacket expressionPacket(EntityMaid maid) {
        return ExpressionChannel.expressionPacket(maid);
    }

    public static boolean liftFaceActive(EntityMaid maid) {
        return ExpressionChannel.liftFaceActive(maid);
    }

    public static float afraidFaceWeight(EntityMaid maid, float partialTick) {
        return ExpressionChannel.afraidFaceWeight(maid, partialTick);
    }

    public static float sackFaceWeight(EntityMaid maid, float partialTick) {
        return ExpressionChannel.sackFaceWeight(maid, partialTick);
    }

    public static void syncExpression(EntityMaid maid) {
        ExpressionChannel.syncExpression(maid);
    }

    public static void temporaryExpression(EntityMaid maid, String expression) {
        ExpressionChannel.temporaryExpression(maid, expression);
    }

    public static void clearTransientExpression(EntityMaid maid) {
        ExpressionChannel.clearTransientExpression(maid);
    }

    public static void serverTick(EntityMaid maid) {
        if (isInjuryPose(activeAction(maid)) && hasAttackWorkOrTarget(maid)) stop(maid);
        if (!maid.level().isClientSide()) {
            EventExpressionPlayback.tick(maid);
            ExpressionChannel.tickRandomExpression(maid);
            KneelRetchActions.tick(maid);
        }
        if (maid.isSleeping() && isActive(maid) && !isAllowedWhileSleeping(activeAction(maid))) {
            stop(maid);
            return;
        }
        var frame = BodyPlayback.current(maid);
        if (frame == null) {
            if (BodyPlayback.present(maid)) stop(maid);
            return;
        }
        if ("tastetail".equals(frame.action()) && frame.origin() != BodyPlayback.Origin.CONTINUOUS
                && maid.level().getGameTime() - frame.start() >= 45) {
            start(maid, "eattail", duration("eattail"), frame.priority(), false);
            return;
        }
        if (frame.lock()) freeze(maid);
    }

    public static boolean isAllowedWhileSleeping(String action) {
        return "sleep".equals(action) || ActionCatalog.has(action, ActionCatalog.Trait.SLEEP) || action.startsWith("death_");
    }

    /**
     * 外部受力可以调整姿态，当前动作显式锁定移动时不能再注入实体步幅。
     */
    public static boolean locksMovement(EntityMaid maid) {
        return isActive(maid) && currentMovementLock(maid);
    }

    public static boolean isInjuryPose(String action) {
        return "injured_kneel".equals(action) || "morebeg".equals(action);
    }

    /**
     * 攻击职业在选敌间隙也需要行动；其他职业只有在实际锁敌时才让位。
     */
    public static boolean hasAttackWorkOrTarget(EntityMaid maid) {
        return maid.getTask() instanceof IAttackTask
                || isLiveTarget(maid, maid.getTarget())
                || isLiveTarget(maid, maid.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null))
                || isLiveTarget(maid, ((MobAttackTargetAccessor) maid).moreanimation$getMobAttackTarget());
    }

    private static boolean isLiveTarget(EntityMaid maid, LivingEntity target) {
        return target != null && target != maid && target.level() == maid.level()
                && target.isAlive() && !target.isRemoved();
    }

    private static boolean currentMovementLock(EntityMaid maid) {
        var frame = BodyPlayback.current(maid);
        return frame != null && frame.lock();
    }

    public static void freeze(EntityMaid maid) {
        // 停止当前路径并清除走路目标即可，保留导航器与其他模组设置的速度倍率。
        maid.getNavigation().stop();
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        maid.getBrain().eraseMemory(MemoryModuleType.LOOK_TARGET);
        maid.getBrain().eraseMemory(MemoryModuleType.PATH);
        maid.setDeltaMovement(0, maid.getDeltaMovement().y, 0);
    }

    public static int duration(String action) {
        return ActionCatalog.duration(action);
    }
}
