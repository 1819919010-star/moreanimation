package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.compat.network.SessionInput;
import com.github.JumDa5he.moreanimation.compat.network.TailInteractionSessionPacket;
import com.github.JumDa5he.moreanimation.compat.network.TailPoseData;
import com.github.JumDa5he.moreanimation.compat.network.TailPoseSyncPacket;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class TailDragInteractionEvent {
    private static final double START_DISTANCE_SQR = 8.0 * 8.0;
    private static final double INTERACTION_DISTANCE = 1.40;
    private static final double MAX_DISTANCE_SQR = 10.0 * 10.0;
    private static final float MAX_YAW = (float) Math.toRadians(55.0);
    private static final float MIN_PITCH = (float) Math.toRadians(-40.0);
    private static final float MAX_PITCH = (float) Math.toRadians(50.0);
    public static final long OVERSTRETCH_DAMAGE_INTERVAL = 40;
    public static final long OVERSTRETCH_DIALOGUE_COOLDOWN = 400;
    private static final int OVERSTRETCH_DIALOGUE_COUNT = 7;
    private static final int SNIFF_DIALOGUE_COUNT = 7;

    public static boolean controls(EntityMaid maid) {
        return !maid.level().isClientSide && BY_MAID.containsKey(maid.getUUID());
    }

    public static boolean playerBusy(UUID player) {
        return BY_PLAYER.containsKey(player);
    }

    private static final Map<UUID, Session> BY_PLAYER = new HashMap<>();
    private static final Map<UUID, UUID> BY_MAID = new HashMap<>();
    private static final Map<UUID, Long> LAST_OVERSTRETCH_DIALOGUE = new HashMap<>();

    private TailDragInteractionEvent() {
    }

    public static void begin(ServerPlayer player, EntityMaid maid) {
        UUID token = UUID.randomUUID();
        Vec3 maidAnchor = InteractionAnchor.prepare(player, maid, INTERACTION_DISTANCE, START_DISTANCE_SQR,
                InteractionAnimationGuard.Kind.TAIL, token);
        if (maidAnchor == null) return;
        Vec3 playerAnchor = player.position();
        float playerYaw = player.getYRot();
        float playerPitch = player.getXRot();
        float maidYaw = playerYaw;
        boolean sittingBase = maid.isMaidInSittingPose();

        Session session = new Session(player.getUUID(), maid.getUUID(), maid.getId(), maid.level().dimension(),
                playerAnchor, playerYaw, playerPitch, maidAnchor, maidYaw,
                token, new SessionInput.Cursor(token), sittingBase, new OverstretchStatus());
        BY_PLAYER.put(player.getUUID(), session);
        BY_MAID.put(maid.getUUID(), player.getUUID());
        MaidAnimationData.stop(maid);
        session.place(player, maid);
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid),
                new TailPoseSyncPacket(session.ref(), session.token(), true, sittingBase, TailPoseData.EMPTY));
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new TailInteractionSessionPacket(session.ref(), session.token(), true, sittingBase));
    }

    @SubscribeEvent
    public static void trackPose(PlayerEvent.StartTracking event) {
        if (!(event.getTarget() instanceof EntityMaid maid) || !(event.getEntity() instanceof ServerPlayer player))
            return;
        var owner = BY_MAID.get(maid.getUUID());
        var session = owner == null ? null : BY_PLAYER.get(owner);
        if (session == null || session.maidEntityId() != maid.getId()) return;
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new TailPoseSyncPacket(session.ref(), session.token(), true, session.sittingBase(), session.overstretch().latest));
    }

    public static void stopIfCurrent(ServerPlayer player, EntityMaid maid, UUID token) {
        Session session = BY_PLAYER.get(player.getUUID());
        if (session != null && session.token().equals(token) && session.maidId().equals(maid.getUUID())
                && session.maidEntityId() == maid.getId() && session.dimension().equals(maid.level().dimension())) {
            stop(player, maid);
        }
    }

    public static void stop(ServerPlayer player) {
        stop(player, null);
    }

    private static void stop(ServerPlayer player, EntityMaid knownMaid) {
        Session session = BY_PLAYER.remove(player.getUUID());
        if (session == null) return;
        BY_MAID.remove(session.maidId(), session.playerId());
        EntityMaid maid = knownMaid != null ? knownMaid : session.resolveMaid(player);
        if (!session.release(maid)) return;
        if (maid != null) {
            maid.setDeltaMovement(Vec3.ZERO);
            maid.getNavigation().stop();
            if (!maid.isRemoved()) {
                MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid),
                        new TailPoseSyncPacket(session.ref(), session.token(), false, false, TailPoseData.EMPTY));
            }
        }
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new TailInteractionSessionPacket(session.ref(), session.token(), false, false));
    }

    public static void receivePose(ServerPlayer player, SessionInput.Sample sample, TailPoseData pose, boolean overstretch) {
        String tailId = pose.tail();
        boolean grabbed = pose.grabbed(), frozen = pose.frozen();
        float yaw = pose.yaw(), pitch = pose.pitch();
        if (grabbed && frozen) return;
        Session session = BY_PLAYER.get(player.getUUID());
        EntityMaid maid = session == null ? null : session.resolveMaid(player);
        if (session == null || maid == null || !session.input().accept(sample) || !session.valid(player, maid, MAX_DISTANCE_SQR)
                || tailId.isEmpty() || tailId.length() > 128 || !tailId.matches("[A-Za-z0-9_.-]+")
                || !Float.isFinite(yaw) || !Float.isFinite(pitch)) return;
        float safeYaw = grabbed || frozen ? Mth.clamp(yaw, -MAX_YAW, MAX_YAW) : 0;
        float safePitch = grabbed || frozen ? Mth.clamp(pitch, MIN_PITCH, MAX_PITCH) : 0;


        OverstretchStatus status = session.overstretch();
        long now = maid.level().getGameTime();
        boolean sniffing = frozen && !grabbed;
        if (sniffing && !status.sniffing && now - status.lastSniffDialogue >= 40) {
            status.lastSniffDialogue = now;
            int line = maid.getRandom().nextInt(SNIFF_DIALOGUE_COUNT) + 1;
            maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.tail_sniff." + line);
        }
        status.sniffing = sniffing;
        session.overstretch().lastUpdate = now;
        session.overstretch().setActive(grabbed && !frozen && overstretch, maid.level().getGameTime());
        var next = new TailPoseData(tailId, grabbed, frozen, safeYaw, safePitch, pose.segments());
        if (!next.equals(status.latest)) {
            if (!status.latest.tail().equals(tailId) && (status.latest.grabbed() || status.latest.frozen())) {
                var previous = new TailPoseData(status.latest.tail(), false, false, 0, 0);
                MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid),
                        new TailPoseSyncPacket(session.ref(), session.token(), true, session.sittingBase(), previous));
            }
            status.latest = next;
            MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid),
                    new TailPoseSyncPacket(session.ref(), session.token(), true, session.sittingBase(), next));
        }
    }

    @SubscribeEvent
    public static void playerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()
                || !(event.player instanceof ServerPlayer player)) return;
        Session session = BY_PLAYER.get(player.getUUID());
        if (session == null) return;
        EntityMaid maid = session.resolveMaid(player);
        if (maid == null || !session.valid(player, maid, MAX_DISTANCE_SQR)) {
            stop(player);
            return;
        }
        session.hold(player, maid);
        tickOverstretch(session, maid);
    }

    @SubscribeEvent
    public static void playerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) stop(player);
    }

    @SubscribeEvent
    public static void playerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) stop(player);
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        stopForMaid(event.maid());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) stop(player);
    }

    @SubscribeEvent
    public static void entityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof EntityMaid maid)) return;
        stopForMaid(maid);
    }

    public static void stopForMaid(EntityMaid maid) {
        UUID playerId = BY_MAID.get(maid.getUUID());
        if (playerId != null && maid.getServer() != null) {
            ServerPlayer player = maid.getServer().getPlayerList().getPlayer(playerId);
            if (player != null) {
                stop(player, maid);
                return;
            }
        }
        clearDetachedMaid(maid, playerId);
    }

    @SubscribeEvent
    public static void serverStopping(ServerStoppingEvent event) {
        for (Session session : BY_PLAYER.values()) {
            ServerLevel level = event.getServer().getLevel(session.dimension());
            session.release(level != null && level.getEntity(session.maidId()) instanceof EntityMaid maid ? maid : null);
        }
        BY_PLAYER.clear();
        BY_MAID.clear();
        LAST_OVERSTRETCH_DIALOGUE.clear();
    }

    private static void clearDetachedMaid(EntityMaid maid, UUID playerId) {
        Session session = playerId == null ? null : BY_PLAYER.remove(playerId);
        BY_MAID.remove(maid.getUUID());
        LAST_OVERSTRETCH_DIALOGUE.remove(maid.getUUID());
        if (session != null) session.release(maid);
    }

    private static void tickOverstretch(Session session, EntityMaid maid) {
        OverstretchStatus status = session.overstretch();
        if (!status.active) return;
        long now = maid.level().getGameTime();
        if (now - status.lastUpdate > 20) {
            status.setActive(false, now);
            return;
        }
        if (now - status.lastDamageTime < OVERSTRETCH_DAMAGE_INTERVAL) return;
        status.lastDamageTime = now;
        if (!maid.hurt(maid.damageSources().generic(), 1.0f) || !maid.isAlive()) return;

        Long lastDialogue = LAST_OVERSTRETCH_DIALOGUE.get(maid.getUUID());
        if (lastDialogue == null || now - lastDialogue >= OVERSTRETCH_DIALOGUE_COOLDOWN) {
            LAST_OVERSTRETCH_DIALOGUE.put(maid.getUUID(), now);
            int line = maid.getRandom().nextInt(OVERSTRETCH_DIALOGUE_COUNT) + 1;
            maid.getChatBubbleManager().addTextChatBubble(
                    "bubble.moreanimation.tail_overstretch." + line);
        }
    }

    private record Session(UUID playerId, UUID maidId, int maidEntityId, ResourceKey<Level> dimension,
                           Vec3 playerAnchor, float playerYaw, float cameraPitch, Vec3 maidAnchor,
                           float maidYaw, UUID token, SessionInput.Cursor input, boolean sittingBase,
                           OverstretchStatus overstretch) implements InteractionAnchor {
    }

    private static final class OverstretchStatus {
        private TailPoseData latest = TailPoseData.EMPTY;
        private boolean active;
        private long lastDamageTime;
        private long lastUpdate;
        private boolean sniffing;
        private long lastSniffDialogue = -1000;

        private void setActive(boolean active, long now) {
            if (active && !this.active) lastDamageTime = now;
            this.active = active;
        }
    }
}
