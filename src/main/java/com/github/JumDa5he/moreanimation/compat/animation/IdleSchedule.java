package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.compat.event.LeanLookEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidAmbientReactionEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidReactionEvent;
import com.github.JumDa5he.moreanimation.config.MoreAnimationConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

import java.util.List;

/**
 * 每个服务端实体持有一份随机进度。换姿势后重选基础姿态，随机片段的起点不随渲染帧变化。
 */
final class IdleSchedule {
    private static final List<String> SIT = List.of("", "sit2", "weidu");
    private static final List<String> SLEEP = List.of("", "moresleep2", "moresleep3", "moresleep4", "moresleep5", "moresleep6");
    private String pose = "";
    private String base = "";
    private String clip = "";
    private long since;
    private long lastRoll = Long.MIN_VALUE;

    void reset() {
        pose = base = clip = "";
    }

    void stopClip() {
        clip = "";
    }

    String base(EntityMaid maid) {
        String state = maid.isSleeping() ? "sleep" : maid.isMaidInSittingPose() ? "sit" : "stand";
        if ("sleep".equals(state) && !MaidAnimationData.randomSleepPose(maid)) {
            reset();
            return null;
        }
        if (!state.equals(pose)) {
            reset();
            pose = state;
            if (!"stand".equals(state)) {
                List<String> options = "sleep".equals(state) ? SLEEP : SIT;
                base = options.get(maid.getRandom().nextInt(options.size()));
            }
        }
        return base.isEmpty() ? null : base;
    }

    String select(EntityMaid maid) {
        long now = maid.level().getGameTime();
        if (pose.isEmpty() || MaidAmbientReactionEvent.isFearPlaying(maid)) {
            clip = "";
            return null;
        }
        if (!clip.isEmpty() && now >= since && now - since < ActionCatalog.duration(clip)) return clip;
        clip = "";
        String active = MaidAnimationData.activeAction(maid);
        if (!active.isEmpty() && !ActionCatalog.has(active, ActionCatalog.Trait.BASE_POSE)) return null;
        if (lastRoll == now || maid.tickCount % Math.max(1, MoreAnimationConfig.getIntervalTicks(pose)) != 0)
            return null;
        lastRoll = now;
        if (maid.getRandom().nextFloat() >= MoreAnimationConfig.getChance(pose)) return null;
        var pool = MaidAnimationData.enabledActions(maid, pose);
        if (pool.isEmpty()) return null;
        String id = pool.get(maid.getRandom().nextInt(pool.size()));
        if (MaidAmbientReactionEvent.isReaction(id)) {
            MaidAmbientReactionEvent.tryStart(maid, id, "RANDOM_IDLE");
        } else if ("selfpullear".equals(id)) {
            MaidReactionEvent.trySelfPullEar(maid);
        } else if (ActionCatalog.LEAN.equals(id)) {
            LeanLookEvent.tryStartLeanLook(maid, LeanLookEvent.TriggerReason.RANDOM_IDLE);
        } else {
            since = now;
            clip = id;
            return clip;
        }
        return null;
    }

    long elapsed(EntityMaid maid) {
        return clip.isEmpty() ? -1L : maid.level().getGameTime() - since;
    }

    String current(EntityMaid maid, String state) {
        long elapsed = elapsed(maid);
        return state.equals(pose) && elapsed >= 0 && elapsed < ActionCatalog.duration(clip) ? clip : null;
    }
}
