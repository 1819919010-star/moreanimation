package com.github.JumDa5he.moreanimation.sack;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemExpireEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class SackInteractions {
    private static final Map<EntityMaid, Long> LAST_CHANGE = new WeakHashMap<>();
    private static final Set<UUID> PACKING = new HashSet<>();
    private static final Set<AttackEntityEvent> INTERCEPTED = Collections.synchronizedSet(
            Collections.newSetFromMap(new WeakHashMap<>()));

    private SackInteractions() {
    }

    static boolean packing(UUID id) {
        return PACKING.contains(id);
    }

    static boolean canHandle(EntityMaid maid, Player player) {
        return maid.getOwnerUUID() != null ? maid.isOwnedBy(player) : !maid.isTame();
    }

    static void tip(Player player, String key) {
        player.displayClientMessage(Component.translatable("message.moreanimation.sack." + key), true);
    }

    private static boolean cannotStoreNow(EntityMaid maid) {
        return maid.guiOpening || maid.isPassenger() || maid.isVehicle() || maid.isLeashed();
    }

    private static boolean emptyHands(Player player) {
        return player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty();
    }

    private static boolean usable(Player player, EntityMaid maid) {
        return player.isAlive() && !player.isSpectator() && !(player instanceof FakePlayer) && maid.isAlive() && !maid.isRemoved()
                && player.level() == maid.level();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interactAt(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getTarget() instanceof EntityMaid maid) interact(event, maid);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget() instanceof EntityMaid maid) interact(event, maid);
    }

    private static void interact(PlayerInteractEvent event, EntityMaid maid) {
        Player player = event.getEntity();
        if (event.getHand() != InteractionHand.MAIN_HAND || !usable(player, maid)) return;
        MaidSackState state = MaidSackState.of(maid);
        boolean cover = state == MaidSackState.NONE && player.getMainHandItem().is(ModItems.MAID_SACK.get())
                && SackConfig.ENABLED.get();
        boolean justChanged = maid.level() instanceof ServerLevel server
                && LAST_CHANGE.getOrDefault(maid, Long.MIN_VALUE) == server.getGameTime();
        if (!cover && (!emptyHands(player) || !state.active() && !justChanged)) return;
        var result = InteractionResult.sidedSuccess(maid.level().isClientSide);
        if (event instanceof PlayerInteractEvent.EntityInteractSpecific specific) {
            specific.setCancellationResult(result);
            specific.setCanceled(true);
        } else if (event instanceof PlayerInteractEvent.EntityInteract general) {
            general.setCancellationResult(result);
            general.setCanceled(true);
        }
        if (!(maid.level() instanceof ServerLevel level)) return;
        if (!canHandle(maid, player)) {
            tip(player, "not_yours");
            return;
        }
        long now = level.getGameTime();
        if (justChanged) return;
        if (state.active()) {
            var phase = SackPhysics.of(maid).phase();
            if (phase == SackPhysics.Phase.LYING) {
                var hit = SackFootprint.pick(player, 1, player.entityInteractionRange());
                if (hit == null || hit.maid() != maid) return;
                if (SackPhysics.rise(maid)) LAST_CHANGE.put(maid, now);
                else tip(player, "no_space");
                return;
            }
            if (phase == SackPhysics.Phase.FALLING || phase == SackPhysics.Phase.RECOVERING) return;
        }
        if (cover) {
            if (!maid.isTame() && !SackConfig.ALLOW_WILD.get()) {
                tip(player, "wild_disabled");
                return;
            }
            if (cannotStoreNow(maid) || !SackMobility.prepare(maid, player)) {
                tip(player, "busy");
                return;
            }
            player.getMainHandItem().shrink(1);
            change(maid, MaidSackState.OPEN_ON_ENTITY, "cover", now);
            return;
        }
        switch (state) {
            case CLOSED_ON_ENTITY, CLOSED_PLACED -> {
                if (player.isShiftKeyDown()) {
                    MaidSackState open = state == MaidSackState.CLOSED_ON_ENTITY
                            ? MaidSackState.OPEN_ON_ENTITY : MaidSackState.OPEN_PLACED;
                    change(maid, open, "peek", now);
                }
            }
            case OPEN_ON_ENTITY, OPEN_PLACED -> {
                if (!player.isShiftKeyDown()) {
                    MaidSackState closed = state == MaidSackState.OPEN_ON_ENTITY
                            ? MaidSackState.CLOSED_ON_ENTITY : MaidSackState.CLOSED_PLACED;
                    change(maid, closed, "close", now);
                } else if (returnSack(level, maid)) {
                    change(maid, MaidSackState.NONE, "release", now);
                } else {
                    tip(player, "delivery_failed");
                }
            }
            default -> {
            }
        }
    }

    private static void change(EntityMaid maid, MaidSackState next, String line, long now) {
        LAST_CHANGE.put(maid, now);
        MaidSackState.set(maid, next);
        String speaker = maid.isTame() ? "owner" : "wild";
        maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.sack." + speaker + "." + line);
    }

    public static boolean isPackingAttack(AttackEntityEvent event) {
        if (!(event.getTarget() instanceof EntityMaid maid)) return false;
        return INTERCEPTED.contains(event) || MaidSackState.of(maid) == MaidSackState.CLOSED_ON_ENTITY
                && event.getEntity().isShiftKeyDown() && emptyHands(event.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void attack(AttackEntityEvent event) {
        if (!isPackingAttack(event) || !(event.getTarget() instanceof EntityMaid maid)) return;
        event.setCanceled(true);
        INTERCEPTED.add(event);
        Player player = event.getEntity();
        if (!(maid.level() instanceof ServerLevel level) || !usable(player, maid)) return;
        if (!canHandle(maid, player)) {
            tip(player, "not_yours");
            return;
        }
        if (cannotStoreNow(maid) || SackPhysics.of(maid).phase() != SackPhysics.Phase.STABLE) {
            tip(player, "busy");
            return;
        }
        UUID id = maid.getUUID();
        UUID ticket = UUID.randomUUID();
        SackTransitData transit = SackTransitData.get(level);
        if (!PACKING.add(id)) return;
        ItemStack filled = ItemStack.EMPTY;
        ItemEntity dropped = null;
        int slot = -1;
        boolean removingPackedMaid = false;
        try {
            if (transit.ticket(id) != null) {
                tip(player, "busy");
                return;
            }
            filled = FilledMaidSackItem.store(maid, ticket);
            if (!usable(player, maid) || cannotStoreNow(maid) || !canHandle(maid, player)
                    || SackPhysics.of(maid).phase() != SackPhysics.Phase.STABLE
                    || MaidSackState.of(maid) != MaidSackState.CLOSED_ON_ENTITY) return;
            if (!transit.register(id, ticket, FilledMaidSackItem.snapshot(filled, level))) return;
            slot = player.getInventory().getFreeSlot();
            if (slot >= 0) {
                player.getInventory().setItem(slot, filled);
                player.getInventory().setChanged();
            } else {
                dropped = new ItemEntity(level, player.getX(), player.getY(), player.getZ(), filled);
                dropped.setDefaultPickUpDelay();
                dropped.setTarget(player.getUUID());
                if (!level.addFreshEntity(dropped)) {
                    tip(player, "delivery_failed");
                    return;
                }
            }
            if (dropped != null && (dropped.isRemoved() || !FilledMaidSackItem.inTransit(dropped.getItem(), level))
                    || slot >= 0 && (player.getInventory().getItem(slot) != filled || !FilledMaidSackItem.inTransit(filled, level))
                    || !usable(player, maid) || !canHandle(maid, player) || cannotStoreNow(maid)) {
                tip(player, "delivery_failed");
                return;
            }
            removingPackedMaid = true;
            maid.discard();
        } catch (RuntimeException ex) {
            LogUtils.getLogger().warn("收纳麻袋中的女仆失败 {}", id, ex);
            if (!removingPackedMaid || maid.getRemovalReason() != Entity.RemovalReason.DISCARDED) {
                tip(player, "delivery_failed");
            }
        } finally {
            try {
                if (!removingPackedMaid || maid.getRemovalReason() != Entity.RemovalReason.DISCARDED) {
                    transit.finish(id, ticket);
                    if (slot >= 0 && player.getInventory().getItem(slot) == filled) {
                        player.getInventory().setItem(slot, ItemStack.EMPTY);
                        player.getInventory().setChanged();
                    }
                    if (dropped != null && !dropped.isRemoved()) dropped.discard();
                }
            } finally {
                PACKING.remove(id);
            }
        }
    }

    private static boolean returnSack(ServerLevel level, EntityMaid maid) {
        MaidSackState previous = MaidSackState.of(maid);
        if (!previous.active()) return false;
        MaidSackState.set(maid, MaidSackState.NONE);
        ItemEntity sack = new ItemEntity(level, maid.getX(), maid.getY() + 0.15, maid.getZ(),
                new ItemStack(ModItems.MAID_SACK.get()));
        sack.setDefaultPickUpDelay();
        boolean delivered = false;
        try {
            delivered = level.addFreshEntity(sack);
            return delivered;
        } finally {
            if (!delivered) MaidSackState.set(maid, previous);
        }
    }

    public static void confirmedDeath(EntityMaid maid) {
        if (maid.level() instanceof ServerLevel level) returnSack(level, maid);
    }

    @SubscribeEvent
    public static void expire(ItemExpireEvent event) {
        ItemEntity item = event.getEntity();
        if (item.level() instanceof ServerLevel level && item.getItem().is(ModItems.FILLED_MAID_SACK.get())
                && FilledMaidSackItem.inTransit(item.getItem(), level)) {
            // 只在掉落物即将过期时校验在途凭据，原版拾取与投掷照常。
            item.setUnlimitedLifetime();
            event.addExtraLife(1);
        }
    }

    @SubscribeEvent
    public static void removed(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof EntityMaid maid && !event.getLevel().isClientSide) {
            LAST_CHANGE.remove(maid);
            if (maid.getRemovalReason() == Entity.RemovalReason.KILLED) confirmedDeath(maid);
        }
    }
}
