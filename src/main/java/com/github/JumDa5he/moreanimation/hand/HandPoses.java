package com.github.JumDa5he.moreanimation.hand;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.event.HeartCircle;
import com.github.JumDa5he.moreanimation.compat.network.HandMotionPacket;
import com.github.JumDa5he.moreanimation.core.HandItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 手势只跟随本次持有的物品。其他人开始追踪时使用同一份动作和时间。 */
@EventBusSubscriber(modid = "moreanimation")
public final class HandPoses {
    private record Playing(HandMotionPacket packet, ItemStack stack, ItemStack second) {}
    private static final Map<UUID, Playing> ACTIVE = new HashMap<>();

    private HandPoses() {
    }

    public static InteractionHand preferred(Player player) {
        if (!(player.getMainHandItem().getItem() instanceof HandItem)
                && player.getOffhandItem().getItem() instanceof HandItem) return InteractionHand.OFF_HAND;
        return InteractionHand.MAIN_HAND;
    }

    public static boolean holding(Player player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isSleeping()
                && (player.getMainHandItem().getItem() instanceof HandItem
                || player.getOffhandItem().getItem() instanceof HandItem);
    }

    public static boolean both(Player player) {
        return player.getMainHandItem().getItem() instanceof HandItem
                && player.getOffhandItem().getItem() instanceof HandItem;
    }

    private static void send(ServerPlayer player, HandMotion motion, InteractionHand hand, long start, int held, int duration) {
        UUID id = player.getUUID();
        var packet = new HandMotionPacket(id, motion, hand, start, held, duration);
        if (motion != HandMotion.HEART) HeartCircle.stop(player);
        if (motion == HandMotion.IDLE) {
            if (ACTIVE.remove(id) == null) return;
        } else {
            ACTIVE.put(id, new Playing(packet, player.getItemInHand(hand), motion.paired() ? player.getOffhandItem() : null));
        }
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, packet);
    }

    public static void choose(ServerPlayer player, HandMotion gesture) {
        if (!gesture.selectable() || !holding(player) || player.isUsingItem()
                || player.containerMenu != player.inventoryMenu || gesture.paired() && !both(player)) return;
        var current = ACTIVE.get(player.getUUID());
        long now = player.level().getGameTime();
        if (current != null && (current.packet.motion() == HandMotion.FLICK
                || current.packet.motion() == gesture && gesture.duration == 0
                || gesture != HandMotion.IDLE && now >= current.packet.start() && now - current.packet.start() < 2)) return;
        // 已经框住女仆时也必须允许切换手势或复位。
        if (InteractionAnimationGuard.playerBusy(player.getUUID()) && !HeartCircle.active(player)) return;
        send(player, gesture, preferred(player), now, 0, gesture.duration);
    }

    public static void interruptCircle(ServerPlayer player) {
        var current = ACTIVE.get(player.getUUID());
        if (current != null && current.packet.motion() == HandMotion.HEART) reset(player);
    }

    public static void pat(ServerPlayer player, InteractionHand hand) {
        if (holding(player) && !FlickSession.busy(player))
            send(player, HandMotion.PAT, hand, player.level().getGameTime(), 0, 22);
    }

    public static void pushed(ServerPlayer player) {
        if (!holding(player) || InteractionAnimationGuard.playerBusy(player.getUUID())) return;
        var pool = HandMotion.PUSH_GESTURES;
        var choice = pool.get(player.getRandom().nextInt(pool.size()));
        // 倒地前四分之一秒起手，单手比心保留完整的松指收势。
        send(player, choice, preferred(player), player.level().getGameTime() + 25, 0, Math.max(46, choice.duration));
    }

    public static void slap(ServerPlayer player, int direction) {
        send(player, direction < 0 ? HandMotion.LEFT : HandMotion.BACK, preferred(player),
                player.level().getGameTime(), 0, 9);
    }

    public static boolean showingHeart(ServerPlayer player) {
        var current = ACTIVE.get(player.getUUID());
        return current != null && current.packet.motion() == HandMotion.HEART && both(player);
    }

    static boolean flicking(ServerPlayer player) {
        var current = ACTIVE.get(player.getUUID());
        return current != null && current.packet.motion() == HandMotion.FLICK;
    }

    static void flick(ServerPlayer player, InteractionHand hand, long start, int heldTicks) {
        int duration = heldTicks == FlickTiming.CHARGING ? 0 : FlickTiming.finish(heldTicks);
        send(player, HandMotion.FLICK, hand, start, heldTicks, duration);
    }

    static void reset(ServerPlayer player) {
        send(player, HandMotion.IDLE, InteractionHand.MAIN_HAND, player.level().getGameTime(), 0, 0);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (ACTIVE.isEmpty() || !(event.getEntity() instanceof ServerPlayer player)) return;
        var current = ACTIVE.get(player.getUUID());
        if (current == null) return;
        var pose = current.packet();
        long elapsed = player.level().getGameTime() - pose.start();
        boolean patting = pose.motion() == HandMotion.PAT && player.isUsingItem()
                && player.getUsedItemHand() == pose.hand() && player.getUseItem() == current.stack;
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.getItemInHand(pose.hand()) != current.stack
                || current.second != null && (player.getOffhandItem() != current.second || !both(player))
                || !pose.motion().slap() && !holding(player) || pose.duration() > 0 && elapsed >= pose.duration() && !patting) {
            reset(player);
        } else if (pose.motion() == HandMotion.HEART && elapsed >= 12) {
            HeartCircle.tick(player, elapsed);
        }
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer other && event.getEntity() instanceof ServerPlayer viewer) {
            var pose = ACTIVE.get(other.getUUID());
            if (pose != null) PacketDistributor.sendToPlayer(viewer, pose.packet);
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            HeartCircle.stop(player);
            ACTIVE.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        ACTIVE.clear();
    }
}
