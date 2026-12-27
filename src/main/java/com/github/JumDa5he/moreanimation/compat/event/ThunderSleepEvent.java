package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.core.HandItem;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketBed;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.Map;
import java.util.WeakHashMap;

/** 雷雨只改变本段真实睡眠的姿势，不修改床位、日程或本体睡眠状态。 */
@EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class ThunderSleepEvent {
    public static final String ACTION = "thunder_curl_sleep";
    public static final int PRIORITY = MaidAnimationData.PRIORITY_INTERACTION;
    private static final String SESSION_TAG = "moreanimation_thunder_sleep";
    private static final int CONTINUOUS_TICKS = Integer.MAX_VALUE;
    private static final Map<EntityMaid, SleepCycle> CYCLES = new WeakHashMap<>();

    private static final class SleepCycle {
        final String dimension;
        final BlockPos bed;
        boolean used;
        boolean active;

        SleepCycle(String dimension, BlockPos bed, boolean used, boolean active) {
            this.dimension = dimension;
            this.bed = bed.immutable();
            this.used = used;
            this.active = active;
        }
    }

    private ThunderSleepEvent() {}

    /** 客户端只读正式同步的动作；服务端的睡眠锁不依赖渲染或本地天气。 */
    public static boolean isActive(EntityMaid maid) {
        if (maid == null || !maid.isAlive() || maid.isRemoved() || !maid.isSleeping()) return false;
        if (maid.level().isClientSide()) return MaidAnimationData.isActive(maid, ACTION);
        SleepCycle cycle = CYCLES.get(maid);
        return cycle != null ? cycle.active
                : maid.getPersistentData().getCompound(SESSION_TAG).getBoolean("Active");
    }

    /** 由已有女仆逻辑轮询调用；没有新增世界扫描或独立动作计时器。 */
    public static void serverTick(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel level)) return;
        BlockPos sleepingPos = maid.getSleepingPos().orElse(null);
        if (!maid.isAlive() || maid.isRemoved() || !maid.isSleeping() || sleepingPos == null) {
            clearCycle(maid, true);
            return;
        }
        String dimension = level.dimension().location().toString();
        SleepCycle cycle = CYCLES.get(maid);
        if (cycle == null) {
            CompoundTag saved = maid.getPersistentData().getCompound(SESSION_TAG);
            boolean same = saved.getString("Dimension").equals(dimension) && saved.contains("Bed")
                    && NbtUtils.readBlockPos(saved, "Bed").filter(sleepingPos::equals).isPresent();
            cycle = new SleepCycle(dimension, sleepingPos, saved.getBoolean("Used"),
                    same && saved.getBoolean("Active"));
            CYCLES.put(maid, cycle);
            if (!same && saved.getBoolean("Active")) {
                stopOwnPose(maid);
                save(maid, cycle);
            }
        } else if (!cycle.dimension.equals(dimension) || !cycle.bed.equals(sleepingPos)) {
            // 未真正醒来便变更床位时，只撤销姿势，不把它当成新睡眠反复说话。
            finish(maid, cycle);
            cycle = new SleepCycle(dimension, sleepingPos, cycle.used, false);
            CYCLES.put(maid, cycle);
            save(maid, cycle);
        }
        if (cycle.used && !cycle.active) return;
        if (!level.isThundering() || !safe(maid) || !validBed(maid)) {
            if (cycle.active) finish(maid, cycle);
            return;
        }
        if (cycle.active) {
            if (MaidAnimationData.isActive(maid, ACTION)) return;
            if (!MaidAnimationData.activeAction(maid).isEmpty()
                    && MaidAnimationData.activePriority(maid) >= PRIORITY) {
                finish(maid, cycle);
                return;
            }
            // 区块重载只恢复既有姿势，保留去重信息，不再次发送进入台词。
            if (!startPose(maid)) finish(maid, cycle);
            return;
        }
        if (cycle.used || !startPose(maid)) return;
        cycle.used = true;
        cycle.active = true;
        save(maid, cycle);
        maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.thunder_sleep.fear");
    }

    private static boolean startPose(EntityMaid maid) {
        return MaidAnimationData.start(maid, ACTION, CONTINUOUS_TICKS, PRIORITY, false);
    }

    private static boolean safe(EntityMaid maid) {
        String current = MaidAnimationData.activeAction(maid);
        return maid.getTarget() == null && !maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && maid.animationId == 0 && !maid.isPassenger() && !maid.isVehicle()
                && !BrokenLegEvent.isMovementSlowed(maid) && maid.hurtTime == 0
                && !InteractionAnimationGuard.protectedMaid(maid)
                && !MaidAnimationData.isTailInteractionActive(maid) && !MaidAnimationData.isFaceInteractionActive(maid)
                && !StandingHandEvent.controls(maid) && !GroomingSession.controls(maid)
                && !MaidInteractionEvent.isMovementControlled(maid)
                && (current.isEmpty() || ACTION.equals(current)
                    || MaidAnimationData.activePriority(maid) < PRIORITY);
    }

    private static boolean validBed(EntityMaid maid) {
        BlockPos position = maid.getSleepingPos().orElse(null);
        BlanketBed bed = position == null ? null : BlanketBed.resolve(maid.level(), position);
        return bed != null && bed.searchBox().contains(maid.position());
    }

    /** 安抚只停止本功能的连续动作，下一次原有轮询恢复此前正常睡眠选择。 */
    public static boolean soothe(EntityMaid maid, Player player, InteractionHand hand) {
        if (maid.level().isClientSide() || !canSoothe(maid, player, hand)) return false;
        SleepCycle cycle = CYCLES.get(maid);
        if (cycle == null) {
            serverTick(maid);
            cycle = CYCLES.get(maid);
        }
        if (cycle == null || !cycle.active) return false;
        finish(maid, cycle);
        maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.thunder_sleep.soothed");
        return true;
    }

    private static boolean canSoothe(EntityMaid maid, Player player, InteractionHand hand) {
        return isActive(maid) && player.isAlive() && !player.isSpectator()
                && player.level() == maid.level() && player.getUUID().equals(maid.getOwnerUUID())
                && player.distanceToSqr(maid) <= 4.5 * 4.5
                && player.getItemInHand(hand).is(ModItems.HAND.get())
                && player.hasLineOfSight(maid) && validBed(maid);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interactSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        InteractionResult result = interact(event, event.getTarget());
        if (result != InteractionResult.PASS) {
            event.setCancellationResult(result);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        InteractionResult result = interact(event, event.getTarget());
        if (result != InteractionResult.PASS) {
            event.setCancellationResult(result);
            event.setCanceled(true);
        }
    }

    private static InteractionResult interact(PlayerInteractEvent event, Entity target) {
        if (!(target instanceof EntityMaid maid)) return InteractionResult.PASS;
        Player player = event.getEntity();
        InteractionHand hand = event.getHand();
        // 主手可能先打开女仆菜单，保留有独立用途的物品，其他情况交给副手的「手」。
        if (hand == InteractionHand.MAIN_HAND && !(event.getItemStack().getItem() instanceof HandItem)) {
            if (!(player.getOffhandItem().getItem() instanceof HandItem)) return InteractionResult.PASS;
            var main = event.getItemStack();
            if (main.is(ModItems.MAID_SACK.get()) || main.is(ModItems.FILLED_MAID_SACK.get())
                    || main.is(ModItems.GROOMING_BRUSH.get()) || main.is(ModItems.EXPRESSION_ITEM.get())
                    || main.is(net.minecraft.world.item.Items.CAKE)) return InteractionResult.PASS;
            hand = InteractionHand.OFF_HAND;
        }
        var stack = player.getItemInHand(hand);
        return stack.getItem() instanceof HandItem item
                ? item.interactLivingEntity(stack, player, maid, hand) : InteractionResult.PASS;
    }

    private static void finish(EntityMaid maid, SleepCycle cycle) {
        cycle.active = false;
        cycle.used = true;
        save(maid, cycle);
        stopOwnPose(maid);
    }

    private static void stopOwnPose(EntityMaid maid) {
        if (MaidAnimationData.isActive(maid, ACTION)) MaidAnimationData.stop(maid);
    }

    private static void save(EntityMaid maid, SleepCycle cycle) {
        CompoundTag saved = new CompoundTag();
        saved.putString("Dimension", cycle.dimension);
        saved.put("Bed", NbtUtils.writeBlockPos(cycle.bed));
        saved.putBoolean("Used", cycle.used);
        saved.putBoolean("Active", cycle.active);
        maid.getPersistentData().put(SESSION_TAG, saved);
    }

    private static void clearCycle(EntityMaid maid, boolean stopPose) {
        CYCLES.remove(maid);
        maid.getPersistentData().remove(SESSION_TAG);
        if (stopPose) stopOwnPose(maid);
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        HandItem.clearInteraction(event.getEntity());
        if (!(event.getEntity() instanceof EntityMaid maid)) return;
        CYCLES.remove(maid);
        Entity.RemovalReason reason = maid.getRemovalReason();
        // 普通区块卸载保留睡眠去重标签；死亡、移除、换维度不遗留临时锁。
        if (!maid.isAlive() || reason == Entity.RemovalReason.KILLED
                || reason == Entity.RemovalReason.DISCARDED || reason == Entity.RemovalReason.CHANGED_DIMENSION) {
            maid.getPersistentData().remove(SESSION_TAG);
            if (MaidAnimationData.isActive(maid, ACTION)) MaidAnimationData.clearLocal(maid);
        }
    }

    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        CYCLES.clear();
        HandItem.clearInteractions();
    }
}
