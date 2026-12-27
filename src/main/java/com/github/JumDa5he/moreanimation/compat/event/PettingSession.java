package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.animation.BodyPlayback;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 手套只在一次真实的使用期间控制目标。换手、切维度、目标卸载都不能靠旧物品结束另一轮操作。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class PettingSession {
    private record Session(UUID token, UUID owner, MaidRef ref, InteractionHand hand, ItemStack stack, long start) {
    }

    private static final Map<UUID, Session> BY_PLAYER = new HashMap<>();
    private static final Map<UUID, Session> BY_MAID = new HashMap<>();
    private static final String ENTER = "pet_reaction";
    private static final String HOLD = "pet_reaction_hold";

    private PettingSession() {
    }

    public static boolean controls(EntityMaid maid) {
        return maid.level().isClientSide ? InteractionAnimationGuard.type(maid) == InteractionAnimationGuard.Kind.PETTING
                : BY_MAID.containsKey(maid.getUUID());
    }

    public static boolean alreadyHolding(ServerPlayer player, EntityMaid maid, ItemStack stack) {
        Session s = BY_PLAYER.get(player.getUUID());
        return s != null && s.stack() == stack && s.ref().resolve(player.level()) == maid
                && player.isUsingItem() && player.getUseItem() == stack;
    }

    public static boolean begin(ServerPlayer player, EntityMaid maid, InteractionHand hand, ItemStack stack) {
        if (player.isUsingItem() || SustainedForceSessions.controlled(maid) || !maid.isOwnedBy(player)
                || player.getItemInHand(hand) != stack || player.distanceToSqr(maid) > 4.5 * 4.5) return false;
        Session s = new Session(UUID.randomUUID(), player.getUUID(), new MaidRef(maid), hand, stack, maid.level().getGameTime());
        if (!InteractionAnimationGuard.acquire(maid, InteractionAnimationGuard.Kind.PETTING, s.token(), s.owner()))
            return false;
        BY_PLAYER.put(s.owner(), s);
        BY_MAID.put(s.ref().uuid(), s);
        boolean committed = false;
        try {
            player.startUsingItem(hand);
            if (!alreadyHolding(player, maid, stack)) return false;
            committed = MaidAnimationData.requestBody(maid, ENTER, MaidAnimationData.duration(ENTER),
                    MaidAnimationData.PRIORITY_INTERACTION, true);
            return committed;
        } finally {
            if (!committed) {
                finish(s, maid, false);
                if (player.getUseItem() == stack) player.stopUsingItem();
            }
        }
    }

    public static void use(ServerPlayer player, ItemStack stack) {
        Session s = BY_PLAYER.get(player.getUUID());
        if (s == null || s.stack() != stack) return;
        EntityMaid maid = s.ref().resolve(player.level());
        if (!valid(s, player, maid)) {
            finish(s, maid, false);
            if (player.getUseItem() == stack) player.stopUsingItem();
            return;
        }
        if (player.level().getGameTime() - s.start() >= MaidAnimationData.duration(ENTER) && !MaidAnimationData.isActive(maid, HOLD)) {
            if (!MaidAnimationData.requestBody(maid, HOLD, 72000, MaidAnimationData.PRIORITY_INTERACTION, true)) {
                finish(s, maid, false);
                player.stopUsingItem();
            }
        }
    }

    private static boolean valid(Session s, ServerPlayer player, EntityMaid maid) {
        return player != null && player.isAlive() && !player.isSpectator() && maid != null && maid.level() == player.level()
                && player.isUsingItem() && player.getUsedItemHand() == s.hand() && player.getUseItem() == s.stack()
                && player.getItemInHand(s.hand()) == s.stack() && maid.isOwnedBy(player) && player.hasLineOfSight(maid)
                && player.distanceToSqr(maid) <= 4.5 * 4.5 && InteractionAnimationGuard.canAcquire(maid)
                && s.token().equals(InteractionAnimationGuard.session(maid));
    }

    static void tick(EntityMaid maid) {
        Session s = BY_MAID.get(maid.getUUID());
        if (s == null) return;
        var player = maid.getServer().getPlayerList().getPlayer(s.owner());
        if (!valid(s, player, maid)) finish(s, maid, false);
    }

    public static void release(ServerPlayer player, ItemStack stack) {
        Session s = BY_PLAYER.get(player.getUUID());
        if (s != null && s.stack() == stack) finish(s, s.ref().resolve(player.level()), true);
    }

    public static void interrupt(ServerPlayer player, ItemStack stack) {
        Session s = BY_PLAYER.get(player.getUUID());
        if (s != null && s.stack() == stack) finish(s, s.ref().resolve(player.level()), false);
    }

    private static void finish(Session s, EntityMaid maid, boolean normal) {
        if (!BY_PLAYER.remove(s.owner(), s)) return;
        BY_MAID.remove(s.ref().uuid(), s);
        if (normal && maid != null && MaidAnimationData.isActive(maid, ENTER)) {
            BodyPlayback.finishTap(maid, s.token(), MaidAnimationData.duration(ENTER));
        }
        InteractionAnimationGuard.release(s.ref().uuid(), s.token());
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        var entity = event.getEntity();
        Session s = entity instanceof EntityMaid ? BY_MAID.get(entity.getUUID()) : BY_PLAYER.get(entity.getUUID());
        if (s != null) finish(s, null, false);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        for (Session session : new ArrayList<>(BY_PLAYER.values())) finish(session, null, false);
    }
}
