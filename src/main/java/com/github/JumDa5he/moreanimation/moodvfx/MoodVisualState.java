package com.github.JumDa5he.moreanimation.moodvfx;

import java.util.function.IntUnaryOperator;
import java.util.ArrayList;
import java.util.List;

/** 每只女仆一份临时视觉状态，不保存实体、世界或骨骼引用。 */
public final class MoodVisualState {
    public static final int RANDOM_INTERVAL = 1200;
    public static final int SUNNY_DURATION = 60;
    public static final int QUESTION_DURATION = 40;
    public static final int SYMBOL_DURATION = 40;
    public static final int MANUAL_CLOUD_DURATION = 120;

    public enum Effect { NONE, SAD_RAIN_CLOUD, SUNNY_RAINBOW, QUESTION, EXCLAMATION, ANGER, SPEECHLESS }
    public enum Reason { NONE, SAD_REQUIRED, CLEAR_AFTER_SAD, RANDOM_IDLE, MANUAL,
        WAKE_DAILY, OWNER_BLACKLIST, OWNER_CAKE, EXPRESSION_STARTED,
        VERYANGRY_EXPRESSION, WUYU_EXPRESSION, OWNER_ATTACK_COUNTER, MAID_EAT,
        HEAD_PAT, HAND_PUSH, AUTO_BLANKET, MANUAL_BLANKET, OWNER_FINISHED_EATING }

    /** 绘制只读快照；持续来源为零时长，淡出保留最初的入场时间。 */
    public record Snapshot(Effect effect, Reason reason, long startServerTick, int duration,
                           int questionCount, long fadeStartTick) {
        public boolean active(long now) {
            return effect != Effect.NONE && now >= startServerTick
                    && (duration == 0 || now < startServerTick + (long) duration);
        }
    }

    /** 有限事件与持续表情分别保存，任一有效即可维持同一份符号。 */
    private static final class Symbol {
        final Effect effect;
        final Reason expressionReason;
        boolean logical, suppressed, visible;
        long start, pulseUntil, fadeStart = -1, end;
        Reason pulseReason = Reason.NONE;
        Symbol(Effect effect, Reason expressionReason) {
            this.effect = effect;
            this.expressionReason = expressionReason;
        }
        boolean expression(boolean value, long now) {
            if (logical == value) return false;
            logical = value;
            if (!value) suppressed = false;
            return reconcile(now, true);
        }
        boolean pulse(Reason source, long now, int ticks) {
            long until = now + ticks;
            if (pulseUntil == until && pulseReason == source) return false;
            pulseUntil = Math.max(pulseUntil, until);
            pulseReason = source;
            return reconcile(now, false);
        }
        boolean reconcile(long now, boolean expressionEdge) {
            boolean held = logical && !suppressed;
            long previousEnd = end, previousFade = fadeStart, previousStart = start;
            boolean previousVisible = visible;
            if (held) {
                if (!visible || end > 0 && now >= end) start = now;
                visible = true; end = 0; fadeStart = -1;
            } else if (pulseUntil > now || expressionEdge && visible) {
                if (!visible || end > 0 && now >= end) start = now;
                visible = true;
                end = Math.max(end, Math.max(pulseUntil, expressionEdge ? now + 12 : pulseUntil));
                fadeStart = Math.max(start, end - 12);
            } else if (visible && end > 0 && now >= end) {
                visible = false;
            }
            return previousVisible != visible || previousStart != start
                    || previousEnd != end || previousFade != fadeStart;
        }
        void stop() {
            suppressed = logical; visible = false; pulseUntil = 0; end = 0; fadeStart = -1;
        }
        boolean active(long now) { return visible && (end == 0 || now < end); }
        Snapshot snapshot() {
            long elapsed = end == 0 ? 0 : Math.max(1, end - start);
            // 超长世界时间也不溢出网络中的时长；实际淡出仍由结束点决定。
            long effectiveStart = elapsed > Integer.MAX_VALUE ? end - Integer.MAX_VALUE : start;
            return new Snapshot(effect, logical && !suppressed || pulseReason == Reason.NONE ? expressionReason : pulseReason,
                    effectiveStart, end == 0 ? 0 : (int) (end - effectiveStart),
                    effect == Effect.QUESTION ? 1 : 0, fadeStart);
        }
    }

    private Effect effect = Effect.NONE;
    private Reason reason = Reason.NONE;
    private long startServerTick;
    private int duration;
    private int questionCount;
    private boolean sadRequired;
    private boolean sadSuppressed;
    private long nextRandomCheck;
    private final Symbol anger = new Symbol(Effect.ANGER, Reason.VERYANGRY_EXPRESSION);
    private final Symbol speechless = new Symbol(Effect.SPEECHLESS, Reason.WUYU_EXPRESSION);
    private final Symbol foodSunny = new Symbol(Effect.SUNNY_RAINBOW, Reason.MAID_EAT);
    private final Symbol eventQuestion = new Symbol(Effect.QUESTION, Reason.HAND_PUSH);
    private final Symbol eventExclamation = new Symbol(Effect.EXCLAMATION, Reason.MANUAL_BLANKET);

    public MoodVisualState(long now, int stagger) {
        nextRandomCheck = now + 1 + Math.floorMod(stagger, RANDOM_INTERVAL);
    }

    /** 只在逻辑时刻处理边沿；持续乌云不会反复重置开始时间。 */
    public boolean update(long now, boolean sad, boolean idle, boolean randomEnabled,
                          int chancePercent, IntUnaryOperator nextInt) {
        boolean changed = anger.reconcile(now, false) | speechless.reconcile(now, false)
                | foodSunny.reconcile(now, false) | eventQuestion.reconcile(now, false)
                | eventExclamation.reconcile(now, false);
        if (sad != sadRequired) {
            sadRequired = sad;
            if (sad) {
                sadSuppressed = false;
                begin(Effect.SAD_RAIN_CLOUD, Reason.SAD_REQUIRED, now, 0, 0);
                changed = true;
            } else {
                // 停止按钮抑制这一整段悲伤的视觉，不在结束时又自行弹出晴天。
                if (!sadSuppressed) {
                    begin(Effect.SUNNY_RAINBOW, Reason.CLEAR_AFTER_SAD, now, SUNNY_DURATION, 0);
                    changed = true;
                }
                sadSuppressed = false;
            }
        } else if (effect != Effect.NONE && duration > 0
                && (now - startServerTick >= duration || reason == Reason.RANDOM_IDLE && !idle)) {
            begin(sadRequired && !sadSuppressed ? Effect.SAD_RAIN_CLOUD : Effect.NONE,
                    sadRequired && !sadSuppressed ? Reason.SAD_REQUIRED : Reason.NONE, now, 0, 0);
            changed = true;
        }
        if (now < nextRandomCheck) return changed;
        // 即使本次不满足资格也消耗本次检查，不积攒离线或忙碌期间的抽取。
        nextRandomCheck = now + RANDOM_INTERVAL;
        if (!randomEnabled || sadRequired || !idle || active(now)
                || chancePercent <= 0 || nextInt.applyAsInt(100) >= Math.min(100, chancePercent)) return changed;
        boolean sunny = nextInt.applyAsInt(2) == 0;
        begin(sunny ? Effect.SUNNY_RAINBOW : Effect.QUESTION, Reason.RANDOM_IDLE, now,
                sunny ? SUNNY_DURATION : QUESTION_DURATION, sunny ? 0 : 1 + nextInt.applyAsInt(2));
        return true;
    }

    /** 手动和事件请求共用状态；自动晴天不能把仍在哭泣的乌云抢走。 */
    public boolean trigger(Effect next, Reason source, long now) {
        if (next == Effect.NONE || source == Reason.NONE) return false;
        if (next == Effect.ANGER) return anger.pulse(source, now, SYMBOL_DURATION);
        if (next == Effect.SPEECHLESS) return speechless.pulse(source, now, SYMBOL_DURATION);
        if (next == Effect.SUNNY_RAINBOW && (source == Reason.MAID_EAT
                || source == Reason.HEAD_PAT || source == Reason.AUTO_BLANKET))
            return foodSunny.pulse(source, now, SUNNY_DURATION);
        // 确认成功的玩法事件可以在哭泣、睡眠时显示，且不抢走仍有效的乌云。
        if (next == Effect.QUESTION && (source == Reason.HAND_PUSH || source == Reason.OWNER_FINISHED_EATING))
            return eventQuestion.pulse(source, now, QUESTION_DURATION);
        if (next == Effect.EXCLAMATION && (source == Reason.MANUAL_BLANKET
                || source == Reason.OWNER_FINISHED_EATING || source == Reason.EXPRESSION_STARTED))
            return eventExclamation.pulse(source, now, SYMBOL_DURATION);
        if (source != Reason.MANUAL && sadRequired) return false;
        if (effect == next && startServerTick == now && active(now)) return false;
        int ticks = next == Effect.SUNNY_RAINBOW ? SUNNY_DURATION
                : next == Effect.SAD_RAIN_CLOUD ? MANUAL_CLOUD_DURATION : SYMBOL_DURATION;
        begin(next, source, now, ticks, next == Effect.QUESTION ? 1 : 0);
        return true;
    }

    /** 只清理可见效果，不修改真实流泪或表情来源。 */
    public void stop(long now, boolean currentlySad) {
        sadRequired = currentlySad;
        sadSuppressed = currentlySad;
        begin(Effect.NONE, Reason.NONE, now, 0, 0);
        anger.stop(); speechless.stop(); foodSunny.stop(); eventQuestion.stop(); eventExclamation.stop();
    }

    public boolean expressions(long now, boolean veryangry, boolean wuyu) {
        return anger.expression(veryangry, now) | speechless.expression(wuyu, now);
    }

    private void begin(Effect next, Reason nextReason, long now, int ticks, int questions) {
        effect = next;
        reason = nextReason;
        startServerTick = now;
        duration = ticks;
        questionCount = questions;
    }

    public boolean active(long now) {
        return baseActive(now) || anger.active(now) || speechless.active(now) || foodSunny.active(now)
                || eventQuestion.active(now) || eventExclamation.active(now);
    }

    private boolean baseActive(long now) {
        return effect != Effect.NONE && now >= startServerTick
                && (duration == 0 || now - startServerTick < duration);
    }

    /** 只在状态发布时构造快照，不在渲染或每逻辑刻创建集合。 */
    public List<Snapshot> snapshots(long now) {
        List<Snapshot> result = new ArrayList<>(6);
        if (baseActive(now)) result.add(new Snapshot(effect, reason, startServerTick, duration, questionCount, -1));
        mergeEvent(result, foodSunny, now);
        mergeEvent(result, eventQuestion, now);
        mergeEvent(result, eventExclamation, now);
        if (anger.active(now)) result.add(anger.snapshot());
        if (speechless.active(now)) result.add(speechless.snapshot());
        return List.copyOf(result);
    }

    /** 相同图形只发送一份，多个有限来源取较晚的结束时间，不改变各自的业务计时。 */
    private static void mergeEvent(List<Snapshot> snapshots, Symbol event, long now) {
        if (!event.active(now)) return;
        for (int i = 0; i < snapshots.size(); i++) {
            Snapshot existing = snapshots.get(i);
            if (existing.effect() != event.effect) continue;
            if (existing.duration() > 0 && existing.startServerTick() + existing.duration() < event.end)
                snapshots.set(i, event.snapshot());
            return;
        }
        snapshots.add(event.snapshot());
    }

    public boolean needsRandomEligibility(long now) {
        return !sadRequired && (now >= nextRandomCheck || reason == Reason.RANDOM_IDLE && active(now));
    }

    public Effect effect() { return effect; }
    public Reason reason() { return reason; }
    public long startServerTick() { return startServerTick; }
    public int duration() { return duration; }
    public int questionCount() { return questionCount; }
    public long nextRandomCheck() { return nextRandomCheck; }
}
