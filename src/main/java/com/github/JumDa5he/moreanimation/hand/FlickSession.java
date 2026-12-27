package com.github.JumDa5he.moreanimation.hand;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.animation.BodyPlayback;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.network.FlickRequestPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.core.ModDamageTypes;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 服务端确认起手、持续和松键。命中前始终绑定同一玩家、物品和女仆。 */
@EventBusSubscriber(modid = "moreanimation")
public final class FlickSession {
    private static final Map<UUID, FlickSession> PLAYERS = new HashMap<>();
    private static final Map<UUID, FlickSession> MAIDS = new HashMap<>();
    private final UUID player;
    private final UUID token = UUID.randomUUID();
    private final int sequence;
    private final MaidRef target;
    private final InteractionHand slot;
    private final ItemStack hand;
    private final long start;
    private long lastSignal;
    private int held = FlickTiming.CHARGING;

    private FlickSession(ServerPlayer p, FlickRequestPacket packet) {
        player = p.getUUID();
        sequence = packet.sequence();
        target = packet.target();
        slot = HandPoses.preferred(p);
        hand = p.getItemInHand(slot);
        start = lastSignal = p.level().getGameTime();
    }

    public static boolean controls(EntityMaid maid) {
        var s = MAIDS.get(maid.getUUID());
        return s != null && s.target.matches(maid);
    }

    static boolean busy(Player player) {
        return PLAYERS.containsKey(player.getUUID());
    }

    public static boolean inReach(Player p, EntityMaid maid) {
        return maid != null && maid.level() == p.level() && maid.isAlive() && !maid.isRemoved()
                && !maid.isInvisibleTo(p) && maid.isPickable() && p.distanceToSqr(maid) <= 4;
    }

    private static boolean available(ServerPlayer player, EntityMaid maid) {
        return HandPoses.holding(player)
                && !player.isUsingItem() && player.containerMenu == player.inventoryMenu
                && inReach(player, maid) && maid.isOwnedBy(player) && player.hasLineOfSight(maid)
                && InteractionAnimationGuard.canAcquire(maid) && !SustainedForceSessions.controlled(maid);
    }

    /** 手物品的近距离交互共用距离、视线和归属校验。 */
    public static boolean handTarget(ServerPlayer player, EntityMaid maid) {
        return available(player, maid) && aiming(player, maid);
    }

    private static boolean aiming(ServerPlayer player, EntityMaid maid) {
        var eye = player.getEyePosition();
        var box = maid.getBoundingBox().inflate(.12);
        if (box.contains(eye)) return true;
        var hit = box.clip(eye, eye.add(player.getLookAngle().scale(3)));
        return hit.isPresent() && player.level().clip(new ClipContext(eye, hit.get(), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getType() == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    public static void input(ServerPlayer player, FlickRequestPacket packet) {
        var s = PLAYERS.get(player.getUUID());
        if (packet.phase() == FlickRequestPacket.Phase.PRESS) {
            if (s != null || !HandPoses.holding(player) || HandPoses.flicking(player)) return;
            var maid = packet.target().resolve(player.level());
            if (player.getMainHandItem().is(ModItems.JADE_FOOT.get()) || !handTarget(player, maid)) {
                player.displayClientMessage(Component.translatable("message.moreanimation.flick.target"), true);
                return;
            }
            HandPoses.interruptCircle(player);
            s = new FlickSession(player, packet);
            if (!InteractionAnimationGuard.acquire(maid, InteractionAnimationGuard.Kind.FLICK, s.token, s.player)) return;
            PLAYERS.put(s.player, s);
            MAIDS.put(maid.getUUID(), s);
            MaidAnimationData.freeze(maid);
            HandPoses.flick(player, s.slot, s.start, s.held);
            return;
        }
        if (s == null || packet.sequence() != s.sequence || !s.target.equals(packet.target())) return;
        if (packet.phase() == FlickRequestPacket.Phase.CANCEL) {
            s.cancel(player);
            return;
        }
        if (s.held != FlickTiming.CHARGING) return;
        long now = player.level().getGameTime();
        s.lastSignal = now;
        if (packet.phase() == FlickRequestPacket.Phase.RELEASE) {
            s.held = (int) Math.max(0, Math.min(Integer.MAX_VALUE - FlickTiming.LENGTH, now - s.start));
            HandPoses.flick(player, s.slot, s.start, s.held);
        }
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (PLAYERS.isEmpty() || !(event.getEntity() instanceof ServerPlayer p)) return;
        var s = PLAYERS.get(p.getUUID());
        if (s == null) return;
        var maid = s.target.resolve(p.level());
        long now = p.level().getGameTime();
        if (now < s.start || now - s.lastSignal > 60 || p.getItemInHand(s.slot) != s.hand
                || p.getMainHandItem().is(ModItems.JADE_FOOT.get())
                || !available(p, maid) || !s.token.equals(InteractionAnimationGuard.session(maid))) {
            s.cancel(p);
            return;
        }
        MaidAnimationData.freeze(maid);
        maid.getLookControl().setLookAt(p, 30, 25);
        if (s.held == FlickTiming.CHARGING || now - s.start < FlickTiming.impact(s.held)) return;
        try {
            s.hit(maid);
        } finally {
            // 命中后结束交互，手部由 HandPoses 独立播完收势。
            s.release();
        }
    }

    private void hit(EntityMaid maid) {
        String action = FlickTiming.reaction(held);
        int ticks = MaidAnimationData.duration(action);
        if (!MaidAnimationData.requestBody(maid, action, ticks, MaidAnimationData.PRIORITY_INTERACTION, true)) return;
        // 结算期间保留动作所有权，避免通用受伤姿势覆盖专用反应。随后交还玩家输入。
        maid.hurt(ModDamageTypes.playing(maid.level()), FlickTiming.damage(held));
        if (!maid.isAlive() || maid.isRemoved()) return;
        maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation." + action + "." + (1 + maid.getRandom().nextInt(3)));
        BodyPlayback.finishTap(maid, token, ticks);
    }

    private boolean release() {
        if (!PLAYERS.remove(player, this)) return false;
        MAIDS.remove(target.uuid(), this);
        InteractionAnimationGuard.release(target.uuid(), token);
        return true;
    }

    private void cancel(ServerPlayer p) {
        if (release() && p != null && !p.isRemoved()) HandPoses.reset(p);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() || PLAYERS.isEmpty()) return;
        if (event.getEntity() instanceof ServerPlayer p) {
            var s = PLAYERS.get(p.getUUID());
            if (s != null) s.release();
        } else if (event.getEntity() instanceof EntityMaid maid) {
            var s = MAIDS.get(maid.getUUID());
            if (s != null && s.target.matches(maid)) s.cancel(maid.getServer().getPlayerList().getPlayer(s.player));
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        PLAYERS.clear();
        MAIDS.clear();
    }
}
