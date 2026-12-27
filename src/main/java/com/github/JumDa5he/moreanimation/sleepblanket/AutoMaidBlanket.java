package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.IItemHandlerModifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 每段真实睡眠最多取一次地毯，预备姿势不改变床位、日程和女仆任务。
 */
@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class AutoMaidBlanket {
    public static final int SETTLE_TICKS = 30;
    private static final String SESSION_TAG = "moreanimation_auto_blanket_sleep";
    private static final Map<EntityMaid, Session> SESSIONS = new WeakHashMap<>();

    public enum SourceSlot {MAIN_HAND, OFF_HAND, MAID_SLOT}

    record Candidate(SourceSlot source, int slot, ItemStack carpet) {
    }

    record ReturnResult(ItemStack remaining, String target) {
    }

    private static final class Session {
        final BlockPos sleepingPos;
        final String dimension;
        final long generation;
        long due, tuckUntil;
        boolean attempted, scheduled;
        Boolean preparing;

        Session(BlockPos sleepingPos, String dimension, long generation, boolean attempted) {
            this.sleepingPos = sleepingPos.immutable();
            this.dimension = dimension;
            this.generation = generation;
            this.attempted = attempted;
        }
    }

    private AutoMaidBlanket() {
    }

    @SubscribeEvent
    public static void livingTick(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof EntityMaid maid && !maid.level().isClientSide) tick(maid);
    }

    public static void tick(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel level)) return;
        BlockPos sleepingPos = maid.getSleepingPos().orElse(null);
        if (!maid.isAlive() || maid.isRemoved() || !maid.isSleeping() || sleepingPos == null) {
            SESSIONS.remove(maid);
            maid.getPersistentData().remove(SESSION_TAG);
            return;
        }
        String dimension = level.dimension().location().toString();
        Session session = SESSIONS.get(maid);
        if (session == null || !session.sleepingPos.equals(sleepingPos) || !session.dimension.equals(dimension)) {
            CompoundTag saved = maid.getPersistentData().getCompound(SESSION_TAG);
            boolean same = saved.contains("Bed") && saved.getString("Dimension").equals(dimension)
                    && NbtUtils.readBlockPos(saved.getCompound("Bed")).equals(sleepingPos);
            session = new Session(sleepingPos, dimension, same ? saved.getLong("Generation")
                    : Math.max(1, level.getGameTime()), same && saved.getBoolean("Attempted"));
            SESSIONS.put(maid, session);
            save(maid, session);
        }
        if (session.attempted) return;
        if (!SleepBlanketConfig.ENABLED.get() || !SleepBlanketConfig.AUTO_MAID.get()) {
            session.scheduled = false;
            return;
        }
        if (!session.scheduled) {
            session.due = level.getGameTime() + SETTLE_TICKS;
            session.scheduled = true;
        }
        if (level.getGameTime() < session.due) return;
        // 尝试位先提交，失败、无地毯、已有被子都不会在本次睡眠中反复扫描。
        session.attempted = true;
        save(maid, session);
        BlanketBed bed = BlanketBed.resolve(level, sleepingPos);
        if (bed == null || !bed.contains(maid) || SleepBlanketInteraction.existing(level, bed)) return;
        tryCreate(level, maid, bed, session.generation);
    }

    /** 伏卧和抱尾睡姿可能把九尾压在两臂上方。只在确有被子时先留出整理时间。 */
    public static boolean arranging(EntityMaid maid, boolean curled) {
        var session = SESSIONS.get(maid);
        if (session == null) return false;
        if (maid.level().getGameTime() < session.tuckUntil) return true;
        if (!curled || session.attempted || !session.scheduled) return false;
        if (session.preparing == null) {
            boolean found = BlanketCarpets.color(maid.getMainHandItem()) != null
                    || BlanketCarpets.color(maid.getOffhandItem()) != null;
            if (!found) {
                var pack = maid.getAvailableBackpackInv();
                for (int slot = 0; slot < pack.getSlots() && !found; slot++)
                    found = BlanketCarpets.color(pack.getStackInSlot(slot)) != null;
            }
            session.preparing = found && BlanketBed.resolve(maid.level(), session.sleepingPos) != null;
        }
        return session.preparing;
    }

    static void placed(EntityMaid maid, SleepBlanketEntity marker, boolean manual) {
        arrange(maid, marker, BlanketRoutine.FIRST, manual);
    }

    static void arrange(EntityMaid maid, SleepBlanketEntity marker, BlanketRoutine action, boolean mayTurn) {
        if (!SESSIONS.containsKey(maid)) tick(maid);
        var session = SESSIONS.get(maid);
        boolean turn = mayTurn && !maid.isYsmModel() && (MaidAnimationData.isActive(maid, "moresleep5")
                || MaidAnimationData.isActive(maid, "moresleep3"));
        marker.startRoutine(action, turn ? 14 : 3);
        if (session != null) session.tuckUntil = marker.tuckStart() + action.duration;
    }

    private static void save(EntityMaid maid, Session session) {
        // 仅保存去重信息，区块重载不重新拿地毯；清醒后删除，不构成永久互动锁。
        CompoundTag tag = new CompoundTag();
        tag.put("Bed", NbtUtils.writeBlockPos(session.sleepingPos));
        tag.putString("Dimension", session.dimension);
        tag.putLong("Generation", session.generation);
        tag.putBoolean("Attempted", session.attempted);
        maid.getPersistentData().put(SESSION_TAG, tag);
    }

    static List<Candidate> candidates(EntityMaid maid, IItemHandlerModifiable backpack) {
        List<Candidate> candidates = new ArrayList<>();
        add(candidates, SourceSlot.MAIN_HAND, -1, maid.getMainHandItem());
        add(candidates, SourceSlot.OFF_HAND, -1, maid.getOffhandItem());
        // 本体 getAvailableBackpackInv 不包含双手，与 getAvailableInv 区别开，防止重复计权。
        for (int slot = 0; slot < backpack.getSlots(); slot++)
            add(candidates, SourceSlot.MAID_SLOT, slot, backpack.getStackInSlot(slot));
        return candidates;
    }

    private static void add(List<Candidate> candidates, SourceSlot source, int slot, ItemStack stack) {
        if (BlanketCarpets.color(stack) == null) return;
        ItemStack one = stack.copy();
        one.setCount(1);
        candidates.add(new Candidate(source, slot, one));
    }

    static boolean tryCreate(ServerLevel level, EntityMaid maid, BlanketBed bed, long generation) {
        if (maid.level() != level || !SleepBlanketConfig.AUTO_MAID.get()
                || !SleepBlanketConfig.ENABLED.get() || !bed.contains(maid)
                || SleepBlanketInteraction.existing(level, bed)) return false;
        var backpack = maid.getAvailableBackpackInv();
        List<Candidate> candidates = candidates(maid, backpack);
        if (candidates.isEmpty()) return false;
        Candidate chosen = candidates.get(maid.getRandom().nextInt(candidates.size()));
        ItemStack before = current(maid, backpack, chosen).copy();
        if (!sameCarpet(before, chosen.carpet())) return false;
        // 未消耗的临时标记不可返还物品。生成失败不扣除，生成回调之后再核对原槽位。
        SleepBlanketEntity marker = BlanketPlacement.stage(level, bed, maid, chosen.carpet());
        if (marker == null) return false;
        var currentBackpack = maid.getAvailableBackpackInv();
        ItemStack current = current(maid, currentBackpack, chosen);
        if (!SleepBlanketConfig.AUTO_MAID.get() || marker.isRemoved() || !bed.contains(maid)
                || !ItemStack.matches(before, current)) {
            marker.discard();
            return false;
        }
        ItemStack remaining = current.copy();
        remaining.shrink(1);
        try {
            switch (chosen.source()) {
                case MAIN_HAND -> maid.setItemInHand(InteractionHand.MAIN_HAND, remaining);
                case OFF_HAND -> maid.setItemInHand(InteractionHand.OFF_HAND, remaining);
                case MAID_SLOT -> currentBackpack.setStackInSlot(chosen.slot(), remaining);
            }
        } catch (RuntimeException error) {
            LogUtils.getLogger().warn("自动盖被扣除地毯时发生异常，重新核对女仆 {} 的原槽位", maid.getUUID(), error);
        }
        if (!ItemStack.matches(current(maid, currentBackpack, chosen), remaining)) {
            marker.discard();
            return false;
        }
        marker.commitAutoSource(chosen.source(), chosen.slot(), generation);
        placed(maid, marker, false);
        MoodVisualController.blanketCreated(maid, true);
        maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.auto_blanket." + (maid.getRandom().nextInt(2) + 1));
        LogUtils.getLogger().debug("[auto-blanket] created maid={} generation={} attempted=true source={} slot={} candidates={} carpet={}",
                maid.getUUID(), generation, chosen.source(), chosen.slot(), candidates.size(), marker.color());
        return true;
    }

    private static ItemStack current(EntityMaid maid, IItemHandlerModifiable backpack, Candidate candidate) {
        return switch (candidate.source()) {
            case MAIN_HAND -> maid.getMainHandItem();
            case OFF_HAND -> maid.getOffhandItem();
            case MAID_SLOT -> candidate.slot() >= 0 && candidate.slot() < backpack.getSlots()
                    ? backpack.getStackInSlot(candidate.slot()) : ItemStack.EMPTY;
        };
    }

    private static boolean sameCarpet(ItemStack actual, ItemStack expected) {
        return !actual.isEmpty() && ItemStack.isSameItemSameTags(actual, expected);
    }

    /**
     * 返回剩余物品，保留精确标签；只向仍存活的原女仆归还。
     */
    static ReturnResult returnToMaid(EntityMaid maid, SourceSlot source, int slot, ItemStack carpet) {
        if (!maid.isAlive() || maid.isRemoved() || carpet.isEmpty()) return new ReturnResult(carpet, "NONE");
        if (source == SourceSlot.MAIN_HAND || source == SourceSlot.OFF_HAND) {
            InteractionHand hand = source == SourceSlot.MAIN_HAND ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            ItemStack old = maid.getItemInHand(hand);
            if (old.isEmpty()) {
                maid.setItemInHand(hand, carpet.copy());
                return new ReturnResult(ItemStack.EMPTY, source.name());
            }
            if (ItemStack.isSameItemSameTags(old, carpet) && old.getCount() + carpet.getCount() <= old.getMaxStackSize()) {
                ItemStack merged = old.copy();
                merged.grow(carpet.getCount());
                maid.setItemInHand(hand, merged);
                return new ReturnResult(ItemStack.EMPTY, source.name());
            }
        }
        var backpack = maid.getAvailableBackpackInv();
        ItemStack remaining = carpet;
        if (source == SourceSlot.MAID_SLOT && slot >= 0 && slot < backpack.getSlots()) {
            remaining = backpack.insertItem(slot, remaining, false);
            if (remaining.isEmpty()) return new ReturnResult(remaining, "MAID_SLOT");
        }
        for (int index = 0; index < backpack.getSlots() && !remaining.isEmpty(); index++) {
            if (source == SourceSlot.MAID_SLOT && index == slot) continue;
            remaining = backpack.insertItem(index, remaining, false);
        }
        return new ReturnResult(remaining, remaining.isEmpty() ? "MAID_INVENTORY" : "NONE");
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) SESSIONS.remove(maid);
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        SESSIONS.clear();
    }
}
