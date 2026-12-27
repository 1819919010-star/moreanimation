package com.github.JumDa5he.moreanimation.moodvfx;

import com.github.JumDa5he.moreanimation.compat.animation.GameLostAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.BrokenLegEvent;
import com.github.JumDa5he.moreanimation.compat.event.ConfirmedMaidDeathEvent;
import com.github.JumDa5he.moreanimation.compat.event.CryingEvent;
import com.github.JumDa5he.moreanimation.compat.event.EmotionStatusEvents;
import com.github.JumDa5he.moreanimation.compat.event.HugAnimationEvent;
import com.github.JumDa5he.moreanimation.compat.event.ItemInteractionMoodEvent;
import com.github.JumDa5he.moreanimation.compat.event.LeanLookEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskIdle;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 复用既有女仆逻辑循环，临时表只保存维度键、实体标识和少量计时。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class MoodVisualController {
    private static final Logger LOGGER = LogManager.getLogger();
    private static final Map<ResourceKey<Level>, Map<UUID, Entry>> LEVELS = new HashMap<>();
    private static long serial;
    private static final String LAST_WAKE_DAY = "moreanimation_mood_last_wake_day";
    private static final int ITEM_SYMBOL_COOLDOWN = 40;
    private static final int FOOD_REACTION_COOLDOWN = 60;
    public static final double OWNER_FOOD_OBSERVE_RANGE = 6.0D;

    private static final class Entry {
        final int entityId;
        final MoodVisualState state;
        long generation;
        boolean sosad, tears;
        boolean wasSleeping;
        UUID observedOwner;
        long lastLogicTick = Long.MIN_VALUE, lastObservation = Long.MIN_VALUE;
        long nextItemSymbolTick, nextFoodReactionTick;
        boolean wasTempting, wasBlacklist, wasCake, wasSurprising;
        boolean suppressHeldRefuse;
        boolean anyBlacklisted;
        long lastSurpriseStart = Long.MIN_VALUE;

        Entry(EntityMaid maid) {
            entityId = maid.getId();
            state = new MoodVisualState(maid.level().getGameTime(), maid.getUUID().hashCode());
            wasSleeping = maid.isSleeping();
        }
    }

    private MoodVisualController() {
    }

    public static void serverTick(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel)) return;
        if (!maid.isAlive() || maid.isRemoved()) {
            clear(maid);
            return;
        }
        Entry entry = entry(maid);
        long now = maid.level().getGameTime();
        if (entry.lastLogicTick == now) return;
        entry.lastLogicTick = now;
        boolean sosad = MaidAnimationData.isSosadLogicallyActive(maid);
        boolean tears = CryingEvent.hasActiveSources(maid);
        boolean sourcesChanged = entry.sosad != sosad || entry.tears != tears;
        entry.sosad = sosad;
        entry.tears = tears;
        boolean sad = sosad || tears;
        boolean idle = !sad && entry.state.needsRandomEligibility(now) && randomEligible(maid);
        boolean stateChanged = syncExpressionSources(maid, entry, now);
        stateChanged |= entry.state.update(now, sad, idle,
                MoodVisualConfig.ENABLE_RANDOM_MOOD_VISUALS.get(),
                MoodVisualConfig.RANDOM_MOOD_VISUAL_CHANCE_PERCENT.get(), maid.getRandom()::nextInt);
        // 来源变化只刷新调试快照，保留同一效果原本的开始时间和持续期。
        if (stateChanged || sourcesChanged) {
            publish(maid, entry);
            LOGGER.debug("[mood-vfx] 女仆={} 效果={} 原因={} sosad={} 流泪={} 开始={} 持续={} 版本={}",
                    maid.getUUID(), entry.state.effect(), entry.state.reason(), sosad, tears,
                    entry.state.startServerTick(), entry.state.duration(), entry.generation);
        }
        tickWake(maid, entry);
        tickOwnerItem(maid, entry, now);
        tickMaidHands(maid, entry);
    }

    private static Entry entry(EntityMaid maid) {
        Map<UUID, Entry> entries = LEVELS.computeIfAbsent(maid.level().dimension(), ignored -> new HashMap<>());
        Entry entry = entries.get(maid.getUUID());
        if (entry == null || entry.entityId != maid.getId()) {
            entry = new Entry(maid);
            entries.put(maid.getUUID(), entry);
        }
        return entry;
    }

    private static void publish(EntityMaid maid, Entry entry) {
        entry.generation = ++serial;
        PacketDistributor.sendToPlayersTrackingEntity(maid, packet(maid, entry));
    }

    public static boolean trigger(EntityMaid maid, MoodVisualState.Effect effect, MoodVisualState.Reason reason) {
        if (!(maid.level() instanceof ServerLevel) || !maid.isAlive() || maid.isRemoved()) return false;
        Entry entry = entry(maid);
        boolean sourcesChanged = entry.sosad != MaidAnimationData.isSosadLogicallyActive(maid)
                || entry.tears != CryingEvent.hasActiveSources(maid);
        entry.sosad = MaidAnimationData.isSosadLogicallyActive(maid);
        entry.tears = CryingEvent.hasActiveSources(maid);
        boolean sad = entry.sosad || entry.tears;
        long now = maid.level().getGameTime();
        // 先记住真实来源，防止首次打开终端时，下一逻辑帧覆盖手动效果。
        boolean changed = syncExpressionSources(maid, entry, now);
        changed |= entry.state.update(now, sad, false, false, 0, maid.getRandom()::nextInt);
        boolean started = entry.state.trigger(effect, reason, now);
        if (changed || started || sourcesChanged) publish(maid, entry);
        return started;
    }

    public static void stopEffects(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel) || !maid.isAlive() || maid.isRemoved()) return;
        Entry entry = entry(maid);
        entry.sosad = MaidAnimationData.isSosadLogicallyActive(maid);
        entry.tears = CryingEvent.hasActiveSources(maid);
        syncExpressionSources(maid, entry, maid.level().getGameTime());
        entry.state.stop(maid.level().getGameTime(), entry.sosad || entry.tears);
        ItemInteractionMoodEvent.cancelPendingQuestion(maid);
        publish(maid, entry);
    }

    /**
     * 正式表情变化只更新来源边沿，不重新创建短效果。
     */
    public static void expressionStarted(EntityMaid maid, String expression) {
        if (!(maid.level() instanceof ServerLevel) || !maid.isAlive() || maid.isRemoved()) return;
        Entry entry = entry(maid);
        long now = maid.level().getGameTime();
        boolean changed = syncExpressionSources(maid, entry, now);
        if ("chijing".equals(expression) && entry.lastSurpriseStart != MaidAnimationData.expressionStart(maid)) {
            entry.lastSurpriseStart = MaidAnimationData.expressionStart(maid);
            changed |= entry.state.trigger(MoodVisualState.Effect.EXCLAMATION,
                    MoodVisualState.Reason.EXPRESSION_STARTED, now);
        }
        if (changed) publish(maid, entry);
    }

    private static boolean syncExpressionSources(EntityMaid maid, Entry entry, long now) {
        return entry.state.expressions(now,
                MaidAnimationData.isExpressionLogicallyActive(maid, "veryangry")
                        || MaidAnimationData.isExpressionLogicallyActive(maid, "huoda"),
                MaidAnimationData.isExpressionLogicallyActive(maid, "wuyu")
                        || MaidAnimationData.isExpressionLogicallyActive(maid, "nanshou"));
    }

    public static void ownerAttackMilestone(EntityMaid maid) {
        trigger(maid, MoodVisualState.Effect.ANGER, MoodVisualState.Reason.OWNER_ATTACK_COUNTER);
    }

    public static void foodConsumed(EntityMaid maid) {
        trigger(maid, MoodVisualState.Effect.SUNNY_RAINBOW, MoodVisualState.Reason.MAID_EAT);
    }

    public static void headPatted(EntityMaid maid) {
        trigger(maid, MoodVisualState.Effect.SUNNY_RAINBOW, MoodVisualState.Reason.HEAD_PAT);
    }

    public static boolean handPushed(EntityMaid maid) {
        return trigger(maid, MoodVisualState.Effect.QUESTION, MoodVisualState.Reason.HAND_PUSH);
    }

    public static void blanketCreated(EntityMaid maid, boolean automatic) {
        trigger(maid, automatic ? MoodVisualState.Effect.SUNNY_RAINBOW : MoodVisualState.Effect.EXCLAMATION,
                automatic ? MoodVisualState.Reason.AUTO_BLANKET : MoodVisualState.Reason.MANUAL_BLANKET);
    }

    public static void ownerFinishedEating(EntityMaid maid, ItemStack beforeFood) {
        if (beforeFood.isEmpty() || beforeFood.getFoodProperties(null) == null) return;
        trigger(maid, isBlacklistedFood(beforeFood) ? MoodVisualState.Effect.QUESTION : MoodVisualState.Effect.EXCLAMATION,
                MoodVisualState.Reason.OWNER_FINISHED_EATING);
    }

    /**
     * 先记录即将被安抚的真实来源，让同刻开始、结束的哭泣也走正常结束边沿。
     */
    public static void captureCryingForComfort(EntityMaid maid) {
        trigger(maid, MoodVisualState.Effect.NONE, MoodVisualState.Reason.NONE);
    }

    /**
     * 只同步清理后的来源，晴天由已有悲伤结束转换生成，不独立重复请求。
     */
    public static void cryingComforted(EntityMaid maid) {
        trigger(maid, MoodVisualState.Effect.NONE, MoodVisualState.Reason.NONE);
    }

    /**
     * 任一手成立只登记一次，换手或栈数量变化不产生新事件。
     */
    private static void tickMaidHands(EntityMaid maid, Entry entry) {
        boolean any = MaidFoodRules.isBlacklistedFood(maid, maid.getMainHandItem())
                || MaidFoodRules.isBlacklistedFood(maid, maid.getOffhandItem());
        boolean entered = any && !entry.anyBlacklisted;
        entry.anyBlacklisted = any;
        if (entered) MaidAnimationData.requestEventExpression(maid, "nanshou", "BLACKLIST_HAND");
    }

    private static void tickWake(EntityMaid maid, Entry entry) {
        boolean sleeping = maid.isSleeping();
        if (entry.wasSleeping && !sleeping && !EmotionStatusEvents.suppressWakeSunny(maid) && maid.getTarget() == null
                && !maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET) && maid.hurtTime == 0) {
            long day = Math.floorDiv(maid.level().getDayTime(), 24000L);
            var data = maid.getPersistentData();
            if (!data.contains(LAST_WAKE_DAY) || data.getLong(LAST_WAKE_DAY) != day) {
                data.putLong(LAST_WAKE_DAY, day);
                trigger(maid, MoodVisualState.Effect.SUNNY_RAINBOW, MoodVisualState.Reason.WAKE_DAILY);
            }
        }
        entry.wasSleeping = sleeping;
    }

    /**
     * 调用本体三个膳食入口，保留其配置、正则展开和数据包黑名单标签。
     */
    public static boolean isBlacklistedFood(ItemStack stack) {
        return MaidFoodRules.isBlacklistedFood(stack);
    }

    /**
     * 与 MaidBegTask 相同的可见主人、六格和活动区域约束，不推进本体 AI。
     */
    public static boolean canObserveOwner(EntityMaid maid, Player owner) {
        return maid.isAlive() && !maid.isRemoved() && owner.isAlive() && maid.level() == owner.level()
                && maid.isOwnedBy(owner) && owner.closerThan(maid, OWNER_FOOD_OBSERVE_RANGE)
                && maid.isWithinRestriction(owner.blockPosition())
                && maid.getBrain().getMemory(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES)
                .map(visible -> visible.contains(owner)).orElse(false);
    }

    /**
     * 完成进食是单次事件，沿用六格及活动区域并即时确认视线，不依赖延迟传感器。
     */
    public static boolean canObserveFoodOwner(EntityMaid maid, ServerPlayer owner) {
        return maid.isAlive() && !maid.isRemoved() && !maid.isSleeping()
                && owner.isAlive() && !owner.isSpectator() && maid.level() == owner.level()
                && maid.isOwnedBy(owner) && owner.distanceToSqr(maid) <= OWNER_FOOD_OBSERVE_RANGE * OWNER_FOOD_OBSERVE_RANGE
                && maid.isWithinRestriction(owner.blockPosition()) && maid.hasLineOfSight(owner);
    }

    /**
     * 明确持物反馈按实际占用判断，配置工作任务和处于工作时段不等于正在执行工作。
     */
    private static boolean ordinaryReactionAllowed(EntityMaid maid) {
        return !maid.isSleeping() && maid.getTarget() == null
                && !maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && maid.hurtTime == 0 && !BrokenLegEvent.isMovementSlowed(maid)
                && maid.animationId == 0 && !maid.isUsingItem() && !maid.swinging
                && !maid.isPassenger() && !maid.isVehicle()
                && maid.getHealth() >= maid.getMaxHealth() * .3f
                && MaidAnimationData.activePriority(maid) <= MaidAnimationData.PRIORITY_RANDOM
                && !MaidAnimationData.isTailInteractionActive(maid) && !MaidAnimationData.isFaceInteractionActive(maid)
                && !InteractionAnimationGuard.protectedMaid(maid) && !StandingHandEvent.controls(maid)
                && !GroomingSession.controls(maid) && !MaidInteractionEvent.isMovementControlled(maid)
                && !HugAnimationEvent.isHandHoldConflict(maid) && !GameLostAnimation.isRestrained(maid);
    }

    private static void tickOwnerItem(EntityMaid maid, Entry entry, long now) {
        if (!(maid.getOwner() instanceof Player owner) || !canObserveOwner(maid, owner)) {
            entry.observedOwner = null;
            entry.lastObservation = Long.MIN_VALUE;
            entry.wasTempting = entry.wasBlacklist = entry.wasCake = entry.wasSurprising = false;
            entry.suppressHeldRefuse = false;
            return;
        }
        boolean continuous = owner.getUUID().equals(entry.observedOwner) && now == entry.lastObservation + 1;
        boolean tempting = LeanLookEvent.isTempting(maid, owner);
        boolean blacklist = isBlacklistedFood(owner.getMainHandItem());
        boolean cake = owner.getMainHandItem().is(Items.CAKE);
        // 原源码中的“炸弹”明确使用原版 TNT；只替换这两个主手物品的旧反应连接。
        boolean surprising = owner.getMainHandItem().is(Items.TNT) || owner.getMainHandItem().is(Items.END_ROD);
        boolean surpriseEdge = surprising && (!continuous || !entry.wasSurprising);
        boolean switchedToBlacklist = continuous && entry.wasTempting && !entry.wasBlacklist && blacklist;
        boolean blacklistEdge = blacklist && (!continuous || !entry.wasBlacklist);
        boolean cakeEdge = cake && (!continuous || !entry.wasCake);
        if (!continuous || !blacklist) entry.suppressHeldRefuse = false;
        if (switchedToBlacklist) entry.suppressHeldRefuse = true;
        entry.observedOwner = owner.getUUID();
        entry.lastObservation = now;
        entry.wasTempting = tempting;
        entry.wasBlacklist = blacklist;
        entry.wasCake = cake;
        entry.wasSurprising = surprising;
        if (surpriseEdge) MaidAnimationData.requestEventExpression(maid, "chijing", "OWNER_SURPRISE_ITEM");
        // 先消费边沿再检查准入；忙碌时不排队，在同一次持物期间也不补播。
        if (!ordinaryReactionAllowed(maid)) return;
        if (switchedToBlacklist) {
            if (now < entry.nextFoodReactionTick) return;
            entry.nextFoodReactionTick = now + FOOD_REACTION_COOLDOWN;
            if (!maid.getPersistentData().getString("moreanimation_expression").isEmpty()) return;
            String reaction = maid.getRandom().nextBoolean() ? chooseAutomaticAnger(maid) : "wuyu";
            MaidAnimationData.requestEventExpression(maid, reaction, "OWNER_FOOD_SWITCH");
        } else if (now >= entry.nextItemSymbolTick && (blacklistEdge || cakeEdge)) {
            entry.nextItemSymbolTick = now + ITEM_SYMBOL_COOLDOWN;
            trigger(maid, blacklistEdge ? MoodVisualState.Effect.QUESTION : MoodVisualState.Effect.EXCLAMATION,
                    blacklistEdge ? MoodVisualState.Reason.OWNER_BLACKLIST : MoodVisualState.Reason.OWNER_CAKE);
        }
    }

    /**
     * 仅供原本表达生气的自动事件在成立时抽一次，终端及随机池不经过此入口。
     */
    public static String chooseAutomaticAnger(EntityMaid maid) {
        return maid.getRandom().nextBoolean() ? "veryangry" : "huoda";
    }

    public static boolean randomEligible(EntityMaid maid) {
        return maid.isAlive() && !maid.isRemoved() && !maid.isSleeping()
                && maid.getTarget() == null && !maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && maid.hurtTime == 0 && maid.getHealth() >= maid.getMaxHealth() * .3f
                && !BrokenLegEvent.isMovementSlowed(maid) && !maid.isUsingItem() && !maid.swinging
                && maid.animationId == 0 && !maid.isInWaterOrBubble() && !maid.isPassenger()
                && (maid.getTask() instanceof TaskIdle || maid.getScheduleDetail() != Activity.WORK)
                && maid.getNavigation().isDone() && maid.getDeltaMovement().horizontalDistanceSqr() <= .0009
                && MaidAnimationData.activePriority(maid) <= MaidAnimationData.PRIORITY_RANDOM
                && !MaidAnimationData.isTailInteractionActive(maid) && !MaidAnimationData.isFaceInteractionActive(maid)
                && !InteractionAnimationGuard.protectedMaid(maid) && !StandingHandEvent.controls(maid)
                && !GroomingSession.controls(maid) && !MaidInteractionEvent.isMovementControlled(maid)
                && !HugAnimationEvent.isHandHoldConflict(maid) && !GameLostAnimation.isRestrained(maid);
    }

    /**
     * 只让直接切换的本次持物反馈让位，不关闭其他 refuse 或侧头来源。
     */
    public static boolean suppressHeldRefuse(EntityMaid maid) {
        Entry entry = find(maid);
        return entry != null && entry.suppressHeldRefuse
                && entry.lastObservation == maid.level().getGameTime();
    }

    private static void clearOwner(UUID owner) {
        for (Map<UUID, Entry> entries : LEVELS.values()) {
            for (Entry entry : entries.values()) {
                if (!owner.equals(entry.observedOwner)) continue;
                entry.observedOwner = null;
                entry.lastObservation = Long.MIN_VALUE;
                entry.wasTempting = entry.wasBlacklist = entry.wasCake = entry.wasSurprising = false;
                entry.suppressHeldRefuse = false;
            }
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        clearOwner(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        clearOwner(event.getEntity().getUUID());
    }

    private static MoodVisualPacket packet(EntityMaid maid, Entry entry) {
        MoodVisualState state = entry.state;
        return new MoodVisualPacket(maid.getId(), maid.getUUID(), maid.level().dimension().location(),
                state.effect(), state.reason(), state.startServerTick(), state.duration(), entry.generation,
                state.questionCount(), entry.sosad, entry.tears, state.snapshots(maid.level().getGameTime()));
    }

    private static Entry find(EntityMaid maid) {
        Map<UUID, Entry> entries = LEVELS.get(maid.level().dimension());
        Entry entry = entries == null ? null : entries.get(maid.getUUID());
        return entry != null && entry.entityId == maid.getId() ? entry : null;
    }

    /**
     * 晚追踪采用原开始时刻，短效果只显示剩余部分。
     */
    public static void syncTracking(ServerPlayer viewer, EntityMaid maid) {
        if (!maid.isAlive() || maid.isRemoved()) return;
        serverTick(maid);
        Entry entry = find(maid);
        if (entry != null && entry.state.active(maid.level().getGameTime())) {
            PacketDistributor.sendToPlayer(viewer, packet(maid, entry));
        }
    }

    public static void clear(EntityMaid maid) {
        Map<UUID, Entry> entries = LEVELS.get(maid.level().dimension());
        if (entries == null) return;
        Entry entry = entries.remove(maid.getUUID());
        if (entries.isEmpty()) LEVELS.remove(maid.level().dimension());
        if (entry != null) {
            PacketDistributor.sendToPlayersTrackingEntity(maid,
                    new MoodVisualPacket(maid.getId(), maid.getUUID(), maid.level().dimension().location(),
                            MoodVisualState.Effect.NONE, MoodVisualState.Reason.NONE,
                            maid.level().getGameTime(), 0, ++serial, 0, false, false));
            LOGGER.debug("[mood-vfx] 清理女仆={} 原效果={} 维度={}",
                    maid.getUUID(), entry.state.effect(), maid.level().dimension().location());
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) clear(maid);
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        clear(event.maid());
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) LEVELS.remove(level.dimension());
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        LEVELS.clear();
    }
}
