package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.compat.event.BrokenLegEvent;
import com.github.JumDa5he.moreanimation.compat.event.HugAnimationEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidAmbientReactionEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;

import java.util.Set;

/**
 * 跪拜、呕吐与枪口恐惧共用的动作准入和持续保护。
 */
public final class KneelRetchActions {
    public static final Set<String> ACTIONS = Set.of("kneel_bow", "retch", "gunpoint_fear");
    public static final int KNEEL_TICKS = 78, RETCH_TICKS = 144, GUNPOINT_TICKS = 96;
    // 下跪完成后沿用旧行礼的展示窗口，截止和坐姿恢复仍由原行礼流程处理。
    public static final int OWNER_KNEEL_TICKS = KNEEL_TICKS + 48;

    private KneelRetchActions() {
    }

    public static boolean isAction(String action) {
        return ACTIONS.contains(action);
    }

    public static boolean holdsLastFrame(String action) {
        return ActionCatalog.has(action, ActionCatalog.Trait.HOLD_LAST);
    }

    private static boolean safe(EntityMaid maid) {
        return maid != null && !maid.level().isClientSide() && maid.isAlive() && !maid.isRemoved()
                && !maid.isSleeping() && !maid.isPassenger() && !maid.isVehicle()
                && maid.getTarget() == null && !maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && !BrokenLegEvent.isMovementSlowed(maid) && !GameLostAnimation.isRestrained(maid)
                && maid.getHealth() >= maid.getMaxHealth() * .3f
                && !MaidAnimationData.isFaceInteractionActive(maid) && !MaidAnimationData.isTailInteractionActive(maid)
                && !StandingHandEvent.controls(maid) && !GroomingSession.controls(maid)
                && !MaidInteractionEvent.isMovementControlled(maid) && !HugAnimationEvent.isHandHoldConflict(maid)
                && !InteractionAnimationGuard.protectedMaid(maid);
    }

    public static boolean tryManual(EntityMaid maid, String action) {
        if (!isAction(action) || !safe(maid) || maid.hurtTime != 0 || maid.animationId != 0
                || maid.isUsingItem() || maid.swinging || MaidAmbientReactionEvent.isFearPlaying(maid)) return false;
        // 同一播放实例重复点击只忽略，不重置开始时间和呕吐发射进度。
        if (MaidAnimationData.isActive(maid, action)) return true;
        return MaidAnimationData.start(maid, action, MaidAnimationData.duration(action),
                MaidAnimationData.PRIORITY_MANUAL, false);
    }

    public static void tick(EntityMaid maid) {
        if (isAction(MaidAnimationData.activeAction(maid)) && !safe(maid)) MaidAnimationData.stop(maid);
        MaidRetchTriggers.tick(maid);
    }

    /**
     * 终端只释放本轮三个动作；不能停止已经接替它们的高优先级互动。
     */
    public static void stopManual(EntityMaid maid) {
        if (isAction(MaidAnimationData.activeAction(maid))) MaidAnimationData.stop(maid);
    }
}
