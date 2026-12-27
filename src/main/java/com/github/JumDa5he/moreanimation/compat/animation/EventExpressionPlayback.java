package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.compat.event.BrokenLegEvent;
import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidAmbientReactionEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** 有限表情复用原同步和骨骼播放器；每只女仆只保留当前片段及一个合并待播槽。 */
final class EventExpressionPlayback {
    static final Set<String> ONE_SHOT = Set.of("miyan", "chijing", "huoda", "nanshou");
    // 覆盖现有二十秒踢飞等真实占用；这是待播失效上限，不限制下一次事件的触发频率。
    private static final int PENDING_MAX_TICKS = 1200;
    record Frame(String expression, String source, long start, int duration, int priority) {
        boolean live(long now) { return now < start + duration; }
    }
    private record Request(String expression, String source, int priority, long expires) {}
    private static final class State {
        Frame active;
        Request pending;
    }
    private static final Map<EntityMaid, State> STATES = Collections.synchronizedMap(new WeakHashMap<>());

    private EventExpressionPlayback() {}

    static Frame frame(EntityMaid maid) {
        State state = STATES.get(maid);
        return state != null && state.active != null && state.active.live(maid.level().getGameTime())
                ? state.active : null;
    }

    static boolean request(EntityMaid maid, String expression, String source) {
        if (maid == null || !(maid.level() instanceof ServerLevel) || !maid.isAlive() || maid.isRemoved()
                || !MaidAnimationData.EXPRESSIONS.contains(expression)) return false;
        // 睡眠中的普通事件直接失效，避免同一刻醒来后从待播槽补播。
        if (maid.isSleeping()) {
            if (STATES.remove(maid) != null) MaidAnimationData.syncExpression(maid);
            return false;
        }
        long now = maid.level().getGameTime();
        int priority = switch (source) {
            case "EAR_RELEASE" -> 60;
            case "SLAP_AFTERMATH", "ATTACK_WAKE" -> 50;
            case "MANUAL" -> 20;
            case "RANDOM" -> 10;
            default -> 40;
        };
        State state = STATES.computeIfAbsent(maid, ignored -> new State());
        Request request = new Request(expression, source, priority, now + PENDING_MAX_TICKS);
        Frame active = frame(maid);
        if (active != null && active.expression().equals(expression)) {
            // 手动重按和随机候选不追加尾声；独立事件最多合并为下一条，不重置当前起点。
            if (priority > 20) mergePending(state, request);
            return true;
        }
        if (active != null && active.priority() >= priority && !("MANUAL".equals(source) && active.priority() <= 20)) {
            if (priority <= 20) return false;
            mergePending(state, request);
            return true;
        }
        if (!canBegin(maid, source)) {
            if (priority <= 20) return false;
            mergePending(state, request);
            return true;
        }
        begin(maid, state, request, now);
        return true;
    }

    private static void mergePending(State state, Request request) {
        if (state.pending == null || request.priority() > state.pending.priority()) state.pending = request;
    }

    private static void begin(EntityMaid maid, State state, Request request, long now) {
        state.active = new Frame(request.expression(), request.source(), now,
                MaidAnimationData.expressionDuration(request.expression()), request.priority());
        MaidAnimationData.syncExpression(maid);
    }

    /** 只等待真实冲突，不让普通随机身体动作或哭泣来源阻止已经成立的事件。 */
    private static boolean canBegin(EntityMaid maid, String source) {
        if ("RANDOM".equals(source) && !com.github.JumDa5he.moreanimation.compat.event.CryingEvent.expression(maid).isEmpty()) return false;
        if (maid.isSleeping() || maid.isPassenger() || maid.getTarget() != null
                || maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                || BrokenLegEvent.isMovementSlowed(maid) || GameLostAnimation.isRestrained(maid)
                || maid.hurtTime > 0 || maid.animationId != 0 || maid.isUsingItem() || maid.swinging
                || FaceInteractionEvent.controlsFaceBody(maid)) return false;
        var kind = InteractionAnimationGuard.type(maid);
        if (kind != null && !(kind == InteractionAnimationGuard.Kind.FACE
                && ("EAR_RELEASE".equals(source) || "SLAP_AFTERMATH".equals(source)))) return false;
        String action = MaidAnimationData.activeAction(maid);
        int priority = MaidAnimationData.activePriority(maid);
        return action.isEmpty() || !ActionCatalog.HIT_REACTIONS.contains(action)
                && !MaidAmbientReactionEvent.isReaction(action)
                && priority < MaidAnimationData.PRIORITY_INJURED
                && MaidAmbientReactionEvent.ordinaryBody(action, priority);
    }

    static void tick(EntityMaid maid) {
        State state = STATES.get(maid);
        if (state == null) return;
        if (!maid.isAlive() || maid.isRemoved() || maid.isSleeping()
                || MaidAnimationData.activePriority(maid) >= MaidAnimationData.PRIORITY_DEATH) {
            clear(maid);
            MaidAnimationData.syncExpression(maid);
            return;
        }
        long now = maid.level().getGameTime();
        boolean ended = state.active != null && !state.active.live(now);
        if (ended) state.active = null;
        if (state.pending != null && now >= state.pending.expires()) state.pending = null;
        if (state.active == null && state.pending != null && canBegin(maid, state.pending.source())) {
            Request next = state.pending;
            state.pending = null;
            begin(maid, state, next, now);
        } else if (ended) MaidAnimationData.syncExpression(maid);
        if (state.active == null && state.pending == null) STATES.remove(maid);
    }

    static void clear(EntityMaid maid) { STATES.remove(maid); }
    static void clearAll() { STATES.clear(); }
}
