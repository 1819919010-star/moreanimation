package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.event.CryingEvent;
import com.github.JumDa5he.moreanimation.compat.network.ExpressionSyncPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.WeakHashMap;

import static com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData.*;

/**
 * 只选择一次可见表情。被临时遮挡的来源仍按自身时限推进，恢复时不从头播放。
 */
final class ExpressionChannel {
    private ExpressionChannel() {
    }

    private static final Map<EntityMaid, ExpressionFrame> PUBLISHED = new WeakHashMap<>();
    private static final Map<EntityMaid, ExpressionFrame> CLIENT = new WeakHashMap<>();
    private static final ExpressionFrame EMPTY = new ExpressionFrame("", "NONE", Long.MIN_VALUE, 0);
    private static final String MANUAL_EXPRESSION = "moreanimation_expression";
    private static final String RANDOM_EXPRESSION = "moreanimation_random_expression";
    private static final String RANDOM_EXPRESSION_UNTIL = "moreanimation_random_expression_until";
    private static final int RANDOM_INTERVAL = 20 * 30;
    private static final float RANDOM_CHANCE = .25F;
    private static final String RANDOM_EXPRESSION_NEXT_CHECK = "moreanimation_random_expression_next_check";

    static void forget(EntityMaid maid) {
        if (maid.level().isClientSide) CLIENT.remove(maid);
        else {
            PUBLISHED.remove(maid);
            EventExpressionPlayback.clear(maid);
        }
    }

    static void clearServer() {
        PUBLISHED.clear();
        EventExpressionPlayback.clearAll();
    }

    static void clearClient() {
        CLIENT.clear();
    }

    private static boolean visible(EntityMaid maid, ExpressionFrame frame, long now) {
        if (frame == null || !frame.live(now)) return false;
        if (CryingEvent.SACKED_EMOTION.equals(frame.source()) || LIFT_EXPRESSION.equals(frame.source())) {
            return maid.isAlive() && !maid.isSleeping() && activePriority(maid) < PRIORITY_INJURED;
        }
        return true;
    }

    private static ExpressionFrame selected(EntityMaid maid) {
        long now = maid.level().getGameTime();
        if (maid.level().isClientSide) {
            ExpressionFrame frame = CLIENT.get(maid);
            return visible(maid, frame, now) ? frame : EMPTY;
        }
        var sack = CryingEvent.sackFace(maid);
        if (visible(maid, sack, now)) return sack;
        var lift = SustainedForceSessions.liftExpression(maid);
        if (visible(maid, lift, now)) return lift;
        var step = CryingEvent.stepFace(maid);
        if (step != null) return step;
        var event = EventExpressionPlayback.frame(maid);
        if (event != null)
            return new ExpressionFrame(event.expression(), event.source(), event.start(), event.duration());
        var data = maid.getPersistentData();
        String manual = data.getString(MANUAL_EXPRESSION);
        if (!manual.isEmpty()) return new ExpressionFrame(manual, "MANUAL", 0, 0);
        String crying = CryingEvent.expression(maid);
        if (!crying.isEmpty()) return new ExpressionFrame(crying, "CRY", 0, 0);
        long until = data.getLong(RANDOM_EXPRESSION_UNTIL);
        if (now < until) return new ExpressionFrame(data.getString(RANDOM_EXPRESSION), "RANDOM",
                until - TEMP_EXPRESSION_TICKS, TEMP_EXPRESSION_TICKS);
        return EMPTY;
    }

    static String effectiveExpression(EntityMaid maid) {
        return selected(maid).expression();
    }

    /**
     * 供独立视觉读取逻辑来源，不受本帧骨骼让位或玩脸反馈控制。
     */
    static boolean isSosadLogicallyActive(EntityMaid maid) {
        CompoundTag data = maid.getPersistentData();
        return "sosad".equals(data.getString(MANUAL_EXPRESSION))
                || maid.level().getGameTime() < data.getLong(RANDOM_EXPRESSION_UNTIL)
                && "sosad".equals(data.getString(RANDOM_EXPRESSION))
                || CryingEvent.logicalSosadActive(maid) || CryingEvent.stepFace(maid) != null;
    }

    /**
     * 表情临时让位不等于来源结束，视觉按各自逻辑寿命判断。
     */
    static boolean isExpressionLogicallyActive(EntityMaid maid, String expression) {
        var data = maid.getPersistentData();
        var event = EventExpressionPlayback.frame(maid);
        return event != null && expression.equals(event.expression())
                || expression.equals(data.getString(MANUAL_EXPRESSION))
                || maid.level().getGameTime() < data.getLong(RANDOM_EXPRESSION_UNTIL)
                && expression.equals(data.getString(RANDOM_EXPRESSION))
                || expression.equals(CryingEvent.expression(maid));
    }

    static boolean isOneShotExpression(String expression) {
        return EventExpressionPlayback.ONE_SHOT.contains(expression);
    }

    /**
     * 四份本轮资源均明确为四秒；旧表情继续使用原有临时期限。
     */
    static int expressionDuration(String expression) {
        return isOneShotExpression(expression) ? 80 : TEMP_EXPRESSION_TICKS;
    }

    /**
     * 调用方只在真实事件边沿请求；相同事件的重试不得再次抽签或循环提交。
     */
    static boolean requestEventExpression(EntityMaid maid, String expression, String source) {
        return EventExpressionPlayback.request(maid, expression, source);
    }

    static void setManualExpression(EntityMaid maid, String expression) {
        if (!expression.isEmpty() && !EXPRESSIONS.contains(expression)) return;
        if (isOneShotExpression(expression)) {
            if (EventExpressionPlayback.request(maid, expression, "MANUAL"))
                maid.getPersistentData().remove(MANUAL_EXPRESSION);
            return;
        }
        EventExpressionPlayback.clear(maid);
        if (expression.isEmpty()) {
            maid.getPersistentData().remove(MANUAL_EXPRESSION);
            maid.getPersistentData().remove(RANDOM_EXPRESSION);
            maid.getPersistentData().remove(RANDOM_EXPRESSION_UNTIL);
        } else maid.getPersistentData().putString(MANUAL_EXPRESSION, expression);
        syncExpression(maid);
    }

    /**
     * 安抚只移除本轮哭泣表情，保留其他手动或临时表情和身体动作。
     */
    static void clearCryingExpression(EntityMaid maid) {
        if (maid.level().isClientSide()) return;
        CompoundTag data = maid.getPersistentData();
        if ("sosad".equals(data.getString(MANUAL_EXPRESSION))) data.remove(MANUAL_EXPRESSION);
        if ("sosad".equals(data.getString(RANDOM_EXPRESSION))) {
            data.remove(RANDOM_EXPRESSION);
            data.remove(RANDOM_EXPRESSION_UNTIL);
        }
        syncExpression(maid);
    }

    static void setExpressionLocal(EntityMaid maid, String expression) {
        setExpressionLocal(maid, expression, "LEGACY", maid.level().getGameTime(), 0);
    }

    static void setExpressionLocal(EntityMaid maid, String expression, String source, long start, int duration) {
        if (!expression.isEmpty() && !EXPRESSIONS.contains(expression)
                && !("afraid".equals(expression) && (CryingEvent.SACKED_EMOTION.equals(source) || LIFT_EXPRESSION.equals(source))))
            return;
        if (!maid.level().isClientSide) return;
        if (expression.isEmpty()) CLIENT.remove(maid);
        else CLIENT.put(maid, new ExpressionFrame(expression, source, start, Math.max(0, duration)));
    }

    static long expressionStart(EntityMaid maid) {
        return selected(maid).start();
    }

    /**
     * 明确事件和终端只优先自己的轨道；实际鼠标操作和高优先身体姿态仍由原掩码保护。
     */
    static boolean eventExpressionOverridesDaily(EntityMaid maid) {
        if (maid.level().isClientSide()) {
            var frame = CLIENT.get(maid);
            return frame != null && frame.live(maid.level().getGameTime()) && frame.duration() > 0
                    && !CryingEvent.SACKED_EMOTION.equals(frame.source())
                    && !"RANDOM".equals(frame.source());
        }
        var frame = EventExpressionPlayback.frame(maid);
        return frame != null && frame.priority() >= 20;
    }

    private static ExpressionSyncPacket packet(EntityMaid maid, ExpressionFrame frame) {
        return new ExpressionSyncPacket(new MaidRef(maid), frame.expression(), frame.source(), frame.start(), frame.duration());
    }

    static ExpressionSyncPacket expressionPacket(EntityMaid maid) {
        return packet(maid, selected(maid));
    }

    static boolean liftFaceActive(EntityMaid maid) {
        var frame = maid.level().isClientSide() ? CLIENT.get(maid) : SustainedForceSessions.liftExpression(maid);
        return frame != null && LIFT_EXPRESSION.equals(frame.source()) && frame.live(maid.level().getGameTime());
    }

    /**
     * 拎起和套袋共用原有惊恐面部轨道，拎起时身体仍归承重骨骼和惯性控制。
     */
    static float afraidFaceWeight(EntityMaid maid, float partialTick) {
        return liftFaceActive(maid) ? 1 : sackFaceWeight(maid, partialTick);
    }

    /**
     * 持续套袋时为满权重，完全解开后用服务端的同一段时间平滑回落。
     */
    static float sackFaceWeight(EntityMaid maid, float partialTick) {
        var frame = maid.level().isClientSide() ? CLIENT.get(maid) : CryingEvent.sackFace(maid);
        if (frame == null || !CryingEvent.SACKED_EMOTION.equals(frame.source())) return 0;
        if (frame.duration() == 0) return 1;
        float t = Mth.clamp(1 - (maid.level().getGameTime() - frame.start() + partialTick) / frame.duration(), 0, 1);
        return t * t * (3 - 2 * t);
    }

    static void syncExpression(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel)) return;
        var frame = selected(maid);
        var previous = PUBLISHED.put(maid, frame);
        if (frame.equals(previous)) return;
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid), packet(maid, frame));
        MoodVisualController.expressionStarted(maid, frame.expression());
    }

    static void tickRandomExpression(EntityMaid maid) {
        CompoundTag data = maid.getPersistentData();
        long now = maid.level().getGameTime();
        if (!maid.isAlive() || maid.isSleeping() || isTailInteractionActive(maid)) {
            boolean wasVisible = data.getString(MANUAL_EXPRESSION).isEmpty()
                    && !data.getString(RANDOM_EXPRESSION).isEmpty();
            data.remove(RANDOM_EXPRESSION);
            data.remove(RANDOM_EXPRESSION_UNTIL);
            if (wasVisible) syncExpression(maid);
            return;
        }

        if (activePriority(maid) >= PRIORITY_INJURED
                && data.getString(MANUAL_EXPRESSION).isEmpty()
                && !data.getString(RANDOM_EXPRESSION).isEmpty()) {
            data.remove(RANDOM_EXPRESSION);
            data.remove(RANDOM_EXPRESSION_UNTIL);
            syncExpression(maid);
        }

        if (!data.getString(RANDOM_EXPRESSION).isEmpty()
                && now >= data.getLong(RANDOM_EXPRESSION_UNTIL)) {
            data.remove(RANDOM_EXPRESSION);
            data.remove(RANDOM_EXPRESSION_UNTIL);
            syncExpression(maid);
        }

        if (!data.contains(RANDOM_EXPRESSION_NEXT_CHECK, Tag.TAG_LONG)
                || data.getLong(RANDOM_EXPRESSION_NEXT_CHECK) > now + RANDOM_INTERVAL) {
            data.putLong(RANDOM_EXPRESSION_NEXT_CHECK, now + 1 + maid.getRandom().nextInt(RANDOM_INTERVAL));
            return;
        }
        if (now < data.getLong(RANDOM_EXPRESSION_NEXT_CHECK)) return;
        data.putLong(RANDOM_EXPRESSION_NEXT_CHECK, now + RANDOM_INTERVAL);
        if (!data.getString(MANUAL_EXPRESSION).isEmpty()
                || !data.getString(RANDOM_EXPRESSION).isEmpty()
                || EventExpressionPlayback.frame(maid) != null || activePriority(maid) >= PRIORITY_INJURED) return;
        if (InteractionAnimationGuard.protectedMaid(maid)
                || ActionCatalog.HIT_REACTIONS.contains(activeAction(maid))
                || maid.getRandom().nextFloat() >= RANDOM_CHANCE) return;

        String expression = EXPRESSIONS.get(maid.getRandom().nextInt(EXPRESSIONS.size()));
        if (isOneShotExpression(expression)) {
            EventExpressionPlayback.request(maid, expression, "RANDOM");
            return;
        }
        data.putString(RANDOM_EXPRESSION, expression);
        data.putLong(RANDOM_EXPRESSION_UNTIL, now + TEMP_EXPRESSION_TICKS);
        syncExpression(maid);
    }

    /**
     * 复用临时表情期限，不覆盖手动表情，也不改其他来源。
     */
    static void temporaryExpression(EntityMaid maid, String expression) {
        if (!EXPRESSIONS.contains(expression)) return;
        if (isOneShotExpression(expression)) {
            requestEventExpression(maid, expression, "EVENT");
            return;
        }
        var data = maid.getPersistentData();
        data.putString(RANDOM_EXPRESSION, expression);
        data.putLong(RANDOM_EXPRESSION_UNTIL, maid.level().getGameTime() + TEMP_EXPRESSION_TICKS);
        syncExpression(maid);
    }

    static void clearTransientExpression(EntityMaid maid) {
        EventExpressionPlayback.clear(maid);
        CompoundTag data = maid.getPersistentData();
        data.remove(RANDOM_EXPRESSION);
        data.remove(RANDOM_EXPRESSION_UNTIL);
        data.remove(RANDOM_EXPRESSION_NEXT_CHECK);
    }

}
