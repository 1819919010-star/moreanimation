package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.GameLostAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.network.CryingSyncPacket;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.config.MoreAnimationConfig;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 服务端只保存来源和期限；客户端仍共用一份原有泪痕渲染。
 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class CryingEvent {
    public static final int AUTO_CRY_AFTER_EVENT_DURATION = 400;
    public static final int RESTRAINT_WAIT_TICKS = 600;
    public static final String SACKED_EMOTION = "SACKED_EMOTION";
    private static final int SACK_RELEASE_TICKS = 100;
    private static final Map<UUID, State> STATES = new HashMap<>();

    private record Source(long start, long end) {
    }

    private static final class State {
        final EntityMaid maid;
        final int form;
        final CryDamageCounter damage = new CryDamageCounter();
        final EnumMap<CryReason, Source> sources = new EnumMap<>(CryReason.class);
        UUID manualOwner;
        MaidAnimationData.ExpressionFrame sackFace;
        long sadUntil, severeStart = Long.MIN_VALUE, severeEnd;
        final RestraintCycle restraint = new RestraintCycle();

        State(EntityMaid maid) {
            this.maid = maid;
            form = MaidAnimationData.formMode(maid);
        }

        // 哭泣原因属于女仆。换装只影响客户端的泪痕位置，不能中断来源或重置计时。
        boolean sameSubject(EntityMaid current) {
            return maid == current && form == MaidAnimationData.formMode(current);
        }
    }

    public static String model(EntityMaid m) {
        return m.getModelId() + "|" + m.isYsmModel() + "|" + m.getYsmModelId() + "|" + m.getYsmModelTexture() + "|" + MaidAnimationData.formMode(m);
    }

    // 保留原同步包的模型字段，只要求末尾的形态一致，允许客户端独立换装。
    public static boolean matchesForm(EntityMaid maid, String model) {
        return model.endsWith("|" + MaidAnimationData.formMode(maid));
    }

    private static State state(EntityMaid maid) {
        State s = STATES.get(maid.getUUID());
        if (s != null && !s.sameSubject(maid)) {
            clear(s.maid);
            s = null;
        }
        if (s == null) {
            s = new State(maid);
            STATES.put(maid.getUUID(), s);
        }
        return s;
    }

    private static boolean valid(EntityMaid maid) {
        return !maid.level().isClientSide() && maid.isAlive() && !maid.isRemoved();
    }

    /**
     * 手动与自动泪水共用来源表，不让头顶视觉另存一份哭泣开关。
     */
    public static void setManualCrying(EntityMaid maid, boolean enabled) {
        if (!valid(maid)) return;
        if (enabled) {
            State s = state(maid);
            s.manualOwner = maid.getOwnerUUID();
            holdCrying(maid, CryReason.MANUAL);
        } else {
            State s = STATES.get(maid.getUUID());
            if (s != null && s.maid == maid) removeManual(s);
        }
    }

    private static void removeManual(State s) {
        s.manualOwner = null;
        if (s.sources.remove(CryReason.MANUAL) != null) send(s.maid, CryReason.MANUAL, new Source(0, 0));
    }

    public static boolean hasActiveSources(EntityMaid maid) {
        State s = STATES.get(maid.getUUID());
        if (s == null || s.maid != maid) return false;
        long now = maid.level().getGameTime();
        for (Source source : s.sources.values()) if (source.end > now) return true;
        return false;
    }

    public static boolean isSourceActive(EntityMaid maid, CryReason reason) {
        State s = STATES.get(maid.getUUID());
        Source source = s != null && s.maid == maid ? s.sources.get(reason) : null;
        return source != null && source.end > maid.level().getGameTime();
    }

    public static MaidAnimationData.ExpressionFrame sackFace(EntityMaid maid) {
        State state = STATES.get(maid.getUUID());
        return state != null && state.maid == maid ? state.sackFace : null;
    }

    /**
     * 复用套袋状态和真实泪水来源；只有套上、完全解开和过渡到期才同步。
     */
    private static void updateSack(EntityMaid maid, State state, long now, boolean sacked) {
        var frame = state.sackFace;
        if (sacked && (frame == null || frame.duration() != 0)) {
            state.sackFace = new MaidAnimationData.ExpressionFrame("afraid", SACKED_EMOTION, now, 0);
            holdCrying(maid, CryReason.SACKED);
        } else if (!sacked && frame != null && frame.duration() == 0) {
            state.sackFace = new MaidAnimationData.ExpressionFrame("afraid", SACKED_EMOTION, now, SACK_RELEASE_TICKS);
            state.sources.remove(CryReason.SACKED);
            send(maid, CryReason.SACKED, new Source(0, 0));
        } else if (!sacked && frame != null && now >= frame.start() + frame.duration()) {
            state.sackFace = null;
        } else {
            return;
        }
        MaidAnimationData.syncExpression(maid);
    }

    /**
     * 表情输出暂时让位不等于逻辑悲伤结束。
     */
    public static boolean logicalSosadActive(EntityMaid maid) {
        State s = STATES.get(maid.getUUID());
        return s != null && s.maid == maid && maid.level().getGameTime() < s.sadUntil;
    }

    public static void steppedOn(EntityMaid maid) {
        if (!valid(maid)) return;
        long now = maid.level().getGameTime();
        State state = state(maid);
        var tears = new Source(now, now + TailStepEvent.SAD_TICKS + 60);
        state.sources.put(CryReason.TAIL_STEP, tears);
        send(maid, CryReason.TAIL_STEP, tears);
        MaidAnimationData.syncExpression(maid);
    }

    public static MaidAnimationData.ExpressionFrame stepFace(EntityMaid maid) {
        State state = STATES.get(maid.getUUID());
        Source tears = state == null ? null : state.sources.get(CryReason.TAIL_STEP);
        return tears != null && state.maid == maid && maid.level().getGameTime() < tears.start + TailStepEvent.SAD_TICKS
                ? new MaidAnimationData.ExpressionFrame("sosad", "TAIL_STEP", tears.start, TailStepEvent.SAD_TICKS) : null;
    }

    public static void startTemporaryCrying(EntityMaid maid, CryReason reason) {
        if (!valid(maid)) return;
        State s = state(maid);
        long now = maid.level().getGameTime();
        Source old = s.sources.get(reason);
        Source next = new Source(old != null && old.end > now ? old.start : now, Math.max(old == null ? 0 : old.end, now + AUTO_CRY_AFTER_EVENT_DURATION));
        if (next.equals(old)) return;
        s.sources.put(reason, next);
        send(maid, reason, next);
    }

    /**
     * 持续来源只在进入时同步一次，解绑/连击收尾再明确转换为有限期限。
     */
    public static void holdCrying(EntityMaid maid, CryReason reason) {
        if (!valid(maid)) return;
        State s = state(maid);
        Source old = s.sources.get(reason);
        long now = maid.level().getGameTime();
        Source next = new Source(old != null && old.end > now ? old.start : now, Long.MAX_VALUE);
        if (next.equals(old)) return;
        s.sources.put(reason, next);
        send(maid, reason, next);
    }

    public static void finishHeldCrying(EntityMaid maid, CryReason reason) {
        if (!valid(maid)) return;
        State s = state(maid);
        Source old = s.sources.get(reason);
        long now = maid.level().getGameTime();
        Source next = new Source(old != null && old.end > now ? old.start : now, now + AUTO_CRY_AFTER_EVENT_DURATION);
        s.sources.put(reason, next);
        send(maid, reason, next);
    }

    public static void cancelFaceCrying(EntityMaid maid) {
        State s = STATES.get(maid.getUUID());
        if (s != null && s.sources.remove(CryReason.FACE_SLAP) != null)
            send(maid, CryReason.FACE_SLAP, new Source(0, 0));
    }

    public static void finishFaceCrying(EntityMaid maid, boolean expression) {
        if (!valid(maid)) return;
        if (expression) sad(maid);
        finishHeldCrying(maid, CryReason.FACE_SLAP);
    }

    private static UUID restraintHolder(EntityMaid maid) {
        return maid.getLeashHolder() == null ? null : maid.getLeashHolder().getUUID();
    }

    private static void tickRestraint(EntityMaid maid, State s, long now, boolean restrained) {
        UUID holder = restrained ? restraintHolder(maid) : null;
        switch (s.restraint.step(restrained, holder, now)) {
            case BEGIN -> holdCrying(maid, CryReason.RESTRAINT);
            case FINISH -> finishHeldCrying(maid, CryReason.RESTRAINT);
            case NONE -> {
            }
        }
    }

    public static boolean canComfort(EntityMaid maid) {
        if (!valid(maid)) return false;
        if (MaidAnimationData.isSosadLogicallyActive(maid)) return true;
        State state = STATES.get(maid.getUUID());
        if (state != null && state.maid == maid) {
            long now = maid.level().getGameTime();
            for (var entry : state.sources.entrySet())
                if (entry.getKey() != CryReason.SACKED && entry.getValue().end > now) return true;
        }
        return false;
    }

    /**
     * 清理本轮真实来源；同段捆绑保持安抚状态，新事件仍可按原阈值再次哭泣。
     */
    public static boolean comfort(EntityMaid maid) {
        if (!canComfort(maid)) return false;
        MoodVisualController.captureCryingForComfort(maid);
        State s = state(maid);
        s.sources.keySet().removeIf(reason -> {
            if (reason == CryReason.SACKED) return false;
            send(maid, reason, new Source(0, 0));
            return true;
        });
        s.manualOwner = null;
        s.sadUntil = 0;
        s.severeStart = Long.MIN_VALUE;
        s.severeEnd = 0;
        s.restraint.comfort(GameLostAnimation.isRestrained(maid), restraintHolder(maid), maid.level().getGameTime());
        FaceInteractionEvent.comfortCryFeedback(maid);
        MaidAnimationData.clearCryingExpression(maid);
        MoodVisualController.cryingComforted(maid);
        return true;
    }

    private static void sad(EntityMaid maid) {
        State s = state(maid);
        s.sadUntil = Math.max(s.sadUntil, maid.level().getGameTime() + MaidAnimationData.TEMP_EXPRESSION_TICKS);
        MaidAnimationData.syncExpression(maid);
    }

    public static String expression(EntityMaid maid) {
        State s = STATES.get(maid.getUUID());
        return s != null && s.maid == maid && s.severeStart == Long.MIN_VALUE && !FaceInteractionEvent.feedbackActive(maid) && maid.level().getGameTime() < s.sadUntil ? "sosad" : "";
    }

    /**
     * 仅在 actuallyHurt 的最终 setHealth 前后出现真实生命下降时调用一次。
     */
    public static void onHealthLoss(EntityMaid maid, DamageSource source, float loss) {
        if (!valid(maid) || !Float.isFinite(loss) || loss <= 0) return;
        State s = state(maid);
        long now = maid.level().getGameTime();
        boolean threshold = s.damage.add(now, loss, MoreAnimationConfig.getCryDamageThreshold());
        // 同一扣血统一分流，先消费累计阈值，再选择唯一反馈，不能靠事件先后碰运气。
        if (MaidInteractionEvent.isSevereInjury(maid, source, loss)) {
            if (s.severeStart != Long.MIN_VALUE && MaidAnimationData.isActive(maid, "injured_kneel")) return;
            int duration = MaidAnimationData.duration("injured_kneel");
            if (MaidAnimationData.injuredAuto(maid) && !MaidAnimationData.hasAttackWorkOrTarget(maid)
                    && MaidAnimationData.requestBody(maid, "injured_kneel", duration, MaidAnimationData.PRIORITY_INJURED, true)) {
                s.severeStart = MaidAnimationData.activeStart(maid);
                s.severeEnd = now + duration;
                MaidAnimationData.syncExpression(maid);
            } else {
                // 其他会话占用身体时保留真实受伤后的情绪反馈，不抢占动作。
                s.severeStart = Long.MIN_VALUE;
                sad(maid);
                startTemporaryCrying(maid, CryReason.SEVERE_INJURY);
            }
        } else if (threshold) {
            // 前一击尚在重伤流程中时合并到它的收尾，不提前覆盖重伤表情。
            if (s.severeStart != Long.MIN_VALUE) return;
            sad(maid);
            startTemporaryCrying(maid, CryReason.DAMAGE_ACCUMULATION);
            maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.cry_damage." + (maid.getRandom().nextInt(5) + 1));
        }
    }

    public static void tick(EntityMaid maid) {
        if (!valid(maid)) {
            clear(maid);
            return;
        }
        boolean restrained = GameLostAnimation.isRestrained(maid);
        State s = STATES.get(maid.getUUID());
        if (s != null && !s.sameSubject(maid)) {
            clear(maid);
            return;
        }
        boolean sacked = MaidSackState.of(maid).active();
        if (s == null && (restrained || sacked)) s = state(maid);
        FaceInteractionEvent.tickCryFeedback(maid);
        if (s == null) return;
        long now = maid.level().getGameTime();
        boolean hadSackFace = s.sackFace != null;
        updateSack(maid, s, now, sacked);
        if (s.sources.containsKey(CryReason.MANUAL) && !Objects.equals(s.manualOwner, maid.getOwnerUUID()))
            removeManual(s);
        tickRestraint(maid, s, now, restrained);
        if (s.severeStart != Long.MIN_VALUE && (now >= s.severeEnd || !MaidAnimationData.isActive(maid, "injured_kneel") || MaidAnimationData.activeStart(maid) != s.severeStart)) {
            s.severeStart = Long.MIN_VALUE;
            sad(maid);
            startTemporaryCrying(maid, CryReason.SEVERE_INJURY);
        }
        var step = s.sources.get(CryReason.TAIL_STEP);
        if (step != null && now == step.start + TailStepEvent.SAD_TICKS) {
            MaidAnimationData.syncExpression(maid);
            if (!maid.isSleeping() && maid.getTarget() == null && !InteractionAnimationGuard.protectedMaid(maid))
                MaidAnimationData.start(maid, "CLEANTAIL", MaidAnimationData.duration("CLEANTAIL"), MaidAnimationData.PRIORITY_INTERACTION, false);
        }
        if (s.sadUntil > 0 && now >= s.sadUntil) {
            s.sadUntil = 0;
            MaidAnimationData.syncExpression(maid);
        }
        var it = s.sources.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (now >= entry.getValue().end) {
                send(maid, entry.getKey(), new Source(0, 0));
                it.remove();
            }
        }
        if (hadSackFace && s.sackFace == null && !restrained && s.sources.isEmpty()
                && s.severeStart == Long.MIN_VALUE && s.sadUntil == 0 && s.damage.accumulated() == 0)
            STATES.remove(maid.getUUID(), s);
    }

    private static CryingSyncPacket packet(EntityMaid maid, CryReason reason, Source source) {
        return new CryingSyncPacket(maid.getId(), maid.getUUID(), maid.level().dimension().location(), model(maid), reason, source.start, source.end);
    }

    private static void send(EntityMaid maid, CryReason reason, Source source) {
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid), packet(maid, reason, source));
    }

    public static void clear(EntityMaid maid) {
        FaceInteractionEvent.clearCryFeedback(maid);
        State s = STATES.remove(maid.getUUID());
        if (s == null) return;
        for (var reason : s.sources.keySet()) send(maid, reason, new Source(0, 0));
        MaidAnimationData.syncExpression(maid);
    }

    @SubscribeEvent
    public static void track(PlayerEvent.StartTracking e) {
        if (e.getEntity() instanceof ServerPlayer p && e.getTarget() instanceof EntityMaid m) {
            State s = STATES.get(m.getUUID());
            if (s == null) return;
            for (var entry : s.sources.entrySet())
                if (entry.getValue().end > m.level().getGameTime())
                    MoreAnimationNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), packet(m, entry.getKey(), entry.getValue()));
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent e) {
        if (!e.getLevel().isClientSide() && e.getEntity() instanceof EntityMaid m) clear(m);
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        clear(event.maid());
    }

    private static void leaveManualOwner(UUID owner) {
        for (State s : STATES.values()) if (owner.equals(s.manualOwner)) removeManual(s);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        leaveManualOwner(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        leaveManualOwner(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent e) {
        STATES.clear();
    }
}
