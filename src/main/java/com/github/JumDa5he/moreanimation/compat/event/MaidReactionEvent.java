package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.tartaricacid.touhoulittlemaid.api.event.MaidAttackEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskIdle;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** 两种轻量反应共用原动作发布与女仆轮询，不创建新的动作调度器。 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class MaidReactionEvent {
    public static final String AFRAID = "afraid", SELF_PULL_EAR = "selfpullear";
    public static final int AFRAID_PRIORITY = 15, AFRAID_TICKS = 100, SELF_PULL_EAR_TICKS = 20 * 5;
    public static final int FOOD_THRESHOLD = 64 * 4, FOOD_COOLDOWN = 3 * 60 * 20;
    private static final Map<EntityMaid, State> STATES = new WeakHashMap<>();
    private static final class State {
        long attackedAt = Long.MIN_VALUE;
        long nextFood;
        OwnerHits hits;
    }

    // 只保留最近四击。两人都须在同一个十二秒窗口内达标，同一人的连续两击最多相隔三秒。
    private static final class OwnerHits {
        final UUID owner;
        final long[] times = new long[4];
        int count;
        boolean pending;

        OwnerHits(UUID owner) {
            this.owner = owner;
        }

        void record(long now) {
            if (count > 0 && times[count - 1] == now) return;
            if (count > 0 && now - times[count - 1] > 60) count = 0;
            if (count == times.length) {
                count--;
                System.arraycopy(times, 1, times, 0, count);
            }
            times[count++] = now;
            pending = count == times.length;
        }

        boolean expired(long now) {
            return count == 0 || now - times[0] > 240;
        }

        boolean ready(UUID currentOwner, long now) {
            return count == times.length && owner.equals(currentOwner) && !expired(now);
        }
    }

    static boolean readyToHug(EntityMaid maid, long now) {
        State state = STATES.get(maid);
        return state != null && state.hits != null && state.hits.ready(maid.getOwnerUUID(), now);
    }

    static void clearHugHits(EntityMaid maid) {
        State state = STATES.get(maid);
        if (state != null) state.hits = null;
    }

    private MaidReactionEvent() {}

    public static boolean isReaction(String action) {
        return ActionCatalog.HIT_REACTIONS.contains(action) || SELF_PULL_EAR.equals(action);
    }

    // 本体主人免伤也会发布此事件；不改变原伤害结果。
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void attacked(MaidAttackEvent event) {
        if (!(event.getSource().getEntity() instanceof Player player)) return;
        EntityMaid maid = event.getMaid();
        rememberAttack(maid);
        // 只从本体的一次近战攻击计数，不重复累计后续伤害事件，也不把玩弄伤害算作殴打。
        if (maid.level().isClientSide() || event.getAmount() <= 0 || !event.getSource().is(DamageTypes.PLAYER_ATTACK)
                || event.getSource().getDirectEntity() != player || !maid.isOwnedBy(player)
                || !InteractionAnimationGuard.isIdleOrCuteAmbient(maid) || !availableForReaction(maid)) return;
        State state = STATES.computeIfAbsent(maid, ignored -> new State());
        if (state.hits == null || !state.hits.owner.equals(player.getUUID())) state.hits = new OwnerHits(player.getUUID());
        state.hits.record(maid.level().getGameTime());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void damaged(LivingDamageEvent event) {
        if (event.getAmount() > 0 && event.getEntity() instanceof EntityMaid maid
                && event.getSource().getEntity() instanceof Player) rememberAttack(maid);
    }

    private static void rememberAttack(EntityMaid maid) {
        if (maid.level().isClientSide() || !safe(maid) || ActionCatalog.HIT_REACTIONS.contains(MaidAnimationData.activeAction(maid))) return;
        STATES.computeIfAbsent(maid, ignored -> new State()).attackedAt = maid.level().getGameTime();
    }

    private static boolean safe(EntityMaid maid) {
        return maid.animationId == 0 && availableForReaction(maid);
    }

    private static boolean availableForReaction(EntityMaid maid) {
        return maid.isAlive() && !maid.isRemoved() && !maid.isSleeping() && !maid.isPassenger() && !maid.isVehicle()
                && maid.getTarget() == null && !maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && !BrokenLegEvent.isMovementSlowed(maid)
                && !MaidAnimationData.isTailInteractionActive(maid) && !MaidAnimationData.isFaceInteractionActive(maid)
                && !StandingHandEvent.controls(maid) && !GroomingSession.controls(maid)
                && !MaidInteractionEvent.isMovementControlled(maid) && !HugAnimationEvent.isHandHoldConflict(maid)
                && !InteractionAnimationGuard.protectedMaid(maid);
    }

    public static boolean canSelfPullEar(EntityMaid maid) {
        return !maid.level().isClientSide() && safe(maid) && maid.onGround()
                && !maid.isInWaterOrBubble() && !maid.isLeashed() && maid.hurtTime == 0
                && !maid.isUsingItem() && !maid.swinging && !maid.isBegging()
                && (maid.isMaidInSittingPose() || maid.isOrderedToSit()
                    || maid.getTask() instanceof TaskIdle || maid.getScheduleDetail() != Activity.WORK)
                && maid.getNavigation().isDone() && maid.getDeltaMovement().horizontalDistanceSqr() <= .0009
                && (MaidAnimationData.activeAction(maid).isEmpty()
                    || ActionCatalog.seatedBase(MaidAnimationData.activeAction(maid))
                        && MaidAnimationData.activePriority(maid) <= MaidAnimationData.PRIORITY_RANDOM);
    }

    public static boolean trySelfPullEar(EntityMaid maid) {
        return canSelfPullEar(maid) && MaidAnimationData.start(maid, SELF_PULL_EAR,
                SELF_PULL_EAR_TICKS, MaidAnimationData.PRIORITY_RANDOM, false);
    }

    public static int blacklistedFoodCount(EntityMaid maid) {
        var inventory = maid.getAvailableBackpackInv();
        int total = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            var stack = inventory.getStackInSlot(slot);
            if (MaidInteractionEvent.isBlacklistedFood(stack)) {
                total += stack.getCount();
                if (total > FOOD_THRESHOLD) return total;
            }
        }
        return total;
    }

    public static void serverTick(EntityMaid maid) {
        if (maid.level().isClientSide()) return;
        if (!maid.isAlive() || maid.isRemoved()) { STATES.remove(maid); return; }
        long now = maid.level().getGameTime();
        String action = MaidAnimationData.activeAction(maid);
        if (isReaction(action) && !safe(maid)) MaidAnimationData.stop(maid);
        State state = STATES.get(maid);
        if (state != null && state.hits != null && state.hits.expired(now)) state.hits = null;
        if (state != null && state.hits != null && state.hits.pending) {
            OwnerHits hits = state.hits;
            hits.pending = false;
            if (hits.ready(maid.getOwnerUUID(), now)
                    && MaidInteractionEvent.requestFearHug(maid, FearHug.Pose.LOOK, FearHug.Trigger.OWNER_HITS)) return;
        }
        if (state != null && state.attackedAt != Long.MIN_VALUE) {
            long hit = state.attackedAt;
            // 留给同次受击的踹飞、重伤等专用反馈先处理；失败直接丢弃，不在它结束后补播。
            if (now > hit) {
                state.attackedAt = Long.MIN_VALUE;
                if (now - hit <= 2 && safe(maid) && MaidAnimationData.activePriority(maid) <= MaidAnimationData.PRIORITY_RANDOM) {
                    var pool = ActionCatalog.HIT_REACTIONS;
                    MaidAnimationData.start(maid, pool.get(maid.getRandom().nextInt(pool.size())), AFRAID_TICKS, AFRAID_PRIORITY, false);
                }
            }
        }
        if (now % 20 != Math.floorMod(maid.getUUID().hashCode(), 20)
                || state != null && now < state.nextFood || !canSelfPullEar(maid)) return;
        if (blacklistedFoodCount(maid) > FOOD_THRESHOLD && trySelfPullEar(maid)) {
            state = STATES.computeIfAbsent(maid, ignored -> new State());
            state.nextFood = now + FOOD_COOLDOWN;
            maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.selfpullear.food");
        }
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) STATES.remove(maid);
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) { STATES.clear(); }
}
