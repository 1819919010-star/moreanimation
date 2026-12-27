package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.compat.event.EarPullEvent;
import com.github.JumDa5he.moreanimation.hand.FlickSession;
import com.github.JumDa5he.moreanimation.compat.event.HeartCircle;
import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.PettingSession;
import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import com.github.JumDa5he.moreanimation.compat.event.TailDragInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.TailStepEvent;
import com.github.JumDa5he.moreanimation.compat.network.InteractionGuardPacket;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.groom.AutoGroomRequest;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 仅登记通过校验的真实会话，不保存实体、世界或永久标签。
 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class InteractionAnimationGuard {
    public enum Kind {TAIL, FACE, HAND, MAID_PAIR, GROOM_WAITING, GROOMING, EAR_PULL, PETTING, TAIL_STEP, FLICK, HEART, HAIR_PULL}

    public record Lease(UUID token, ResourceKey<Level> dimension, Kind kind) {
    }

    private static final SessionIndex<Lease> SERVER = new SessionIndex<>();
    private static final Map<UUID, Lease> CLIENT = new ConcurrentHashMap<>();

    public static boolean protectedMaid(EntityMaid maid) {
        if (maid == null || !maid.isAlive() || maid.isRemoved()) return false;
        return MaidSackState.of(maid).active() || activeLease(maid) != null;
    }

    private static Lease activeLease(EntityMaid maid) {
        Lease lease = maid.level().isClientSide ? CLIENT.get(maid.getUUID()) : SERVER.get(maid.getUUID());
        return lease != null && lease.dimension().equals(maid.level().dimension()) ? lease : null;
    }

    public static boolean protectedClient(UUID id) {
        return CLIENT.containsKey(id);
    }

    // 仅主动拎起和主人连击计数可以越过可爱互动的日常动作。保留他方的动画状态及抓取等独占动作。
    public static boolean isIdleOrCuteAmbient(EntityMaid maid) {
        return switch (maid.animationId) {
            case 0 -> true;
            // 打招呼、清理尾巴、御币舞、雨天甩水和炎热。
            case 100, 120, 137, 189, 190 -> ModList.get().isLoaded("maid_cute_activity");
            default -> false;
        };
    }

    public static boolean canAcquire(EntityMaid maid) {
        return maid != null && maid.isAlive() && !maid.isRemoved() && !maid.isSleeping() && maid.getTarget() == null
                && !MaidSackState.of(maid).active();
    }

    public static UUID participant(UUID player) {
        return SERVER.heldBy(player);
    }

    public static boolean playerBusy(UUID player) {
        return SERVER.heldBy(player) != null;
    }

    private static boolean available(EntityMaid maid) {
        return canAcquire(maid) && maid.level() instanceof ServerLevel
                && SERVER.get(maid.getUUID()) == null
                && MaidAnimationData.activePriority(maid) < MaidAnimationData.PRIORITY_INJURED;
    }

    public static boolean acquire(EntityMaid maid, Kind kind, UUID token, UUID player) {
        if (!available(maid)) return false;
        Lease lease = new Lease(token, maid.level().dimension(), kind);
        String oldAction = MaidAnimationData.activeAction(maid);
        if (!SERVER.claim(maid.getUUID(), token, player, lease)) return false;
        activate(maid, lease, oldAction);
        return true;
    }

    public static boolean acquirePair(EntityMaid first, EntityMaid second, UUID token) {
        if (!available(first) || !available(second) || first.level() != second.level()) return false;
        Lease lease = new Lease(token, first.level().dimension(), Kind.MAID_PAIR);
        String firstAction = MaidAnimationData.activeAction(first);
        String secondAction = MaidAnimationData.activeAction(second);
        if (!SERVER.claimPair(first.getUUID(), second.getUUID(), token, lease)) return false;
        activate(first, lease, firstAction);
        activate(second, lease, secondAction);
        return true;
    }

    private static void activate(EntityMaid maid, Lease lease, String oldAction) {
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid),
                new InteractionGuardPacket(maid, lease, true));
        if (!oldAction.isEmpty() && !permitsBody(maid, oldAction, MaidAnimationData.PRIORITY_INTERACTION)) {
            MaidAnimationData.stop(maid);
        }
    }

    public static Kind type(EntityMaid maid) {
        Lease lease = maid.isAlive() && !maid.isRemoved() ? activeLease(maid) : null;
        return lease == null ? null : lease.kind();
    }

    public static UUID session(EntityMaid maid) {
        Lease lease = maid.isAlive() && !maid.isRemoved() ? activeLease(maid) : null;
        return lease == null ? null : lease.token();
    }

    public static Set<String> ownedGroups(EntityMaid maid) {
        var k = type(maid);
        if (k == null) return Set.of();
        return switch (k) {
            case PETTING, FLICK -> Set.of("INTERACTION_TRACKS");
            case EAR_PULL, HAIR_PULL -> Set.of("HEAD", "EARS");
            case HEART -> Set.of("HEAD", "TORSO");
            case FACE -> Set.of("HEAD", "FACE", "EARS");
            case TAIL, TAIL_STEP -> Set.of("TAIL_CHAINS");
            case GROOMING, GROOM_WAITING -> Set.of("POSE_TRACKS", "GROOM_PARTS");
            case HAND -> Set.of("HAND_TRACKS");
            case MAID_PAIR -> Set.of("INTERACTION_TRACKS");
        };
    }

    public static boolean release(UUID id, UUID token) {
        Lease lease = SERVER.release(id, token);
        if (lease == null) return false;
        var server = ServerLifecycleHooks.getCurrentServer();
        var level = server == null ? null : server.getLevel(lease.dimension());
        if (level != null && level.getEntity(id) instanceof EntityMaid maid && !maid.isRemoved()) {
            BodyPlayback.release(token, maid);
            MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid),
                    new InteractionGuardPacket(maid, lease, false));
        }
        return true;
    }

    public static void receive(UUID id, Lease lease, boolean active) {
        if (active) CLIENT.put(id, lease);
        else CLIENT.computeIfPresent(id, (key, old) -> old.token().equals(lease.token()) ? null : old);
    }

    public static void clearClient() {
        CLIENT.clear();
    }

    public static boolean permitsBody(EntityMaid maid, String action, int priority) {
        if (priority >= MaidAnimationData.PRIORITY_DEATH || maid == null || !maid.isAlive() || maid.isRemoved())
            return true;
        if (MaidSackState.of(maid).active()) return false;
        Lease lease = activeLease(maid);
        if (lease == null) return true;
        if (action == null) return false;
        return switch (lease.kind()) {
            case GROOM_WAITING, GROOMING -> action.equals("moresleep5");
            case PETTING -> action.equals("pet_reaction") || action.equals("pet_reaction_hold");
            case HAIR_PULL -> ActionCatalog.HAIR_STRUGGLE.equals(action);
            case EAR_PULL -> action.equals("ear_pull_left") || action.equals("ear_pull_right");
            case TAIL, HEART -> false;
            case FLICK -> ActionCatalog.has(action, ActionCatalog.Trait.FLICK_REACTION);
            case TAIL_STEP -> ActionCatalog.has(action, ActionCatalog.Trait.TAIL_STEP);
            case FACE -> action.equals("slapright") || action.equals("slapleft")
                    || action.equals(FaceInteractionEvent.CRY_FEEDBACK_ACTION) && FaceInteractionEvent.feedbackActive(maid);
            case HAND -> StandingHandAnimations.ACTIONS.contains(action);
            case MAID_PAIR -> ActionCatalog.has(action, ActionCatalog.Trait.PAIR);
        };
    }

    private static boolean live(EntityMaid maid, Kind kind) {
        return switch (kind) {
            case GROOM_WAITING -> AutoGroomRequest.controls(maid) || GroomingSession.waiting(maid);
            case GROOMING -> GroomingSession.controls(maid);
            case PETTING -> PettingSession.controls(maid);
            case EAR_PULL, HAIR_PULL -> EarPullEvent.controls(maid);
            case TAIL_STEP -> TailStepEvent.controls(maid);
            case FLICK -> FlickSession.controls(maid);
            case HEART -> HeartCircle.controls(maid);
            case TAIL -> TailDragInteractionEvent.controls(maid);
            case FACE -> FaceInteractionEvent.controls(maid);
            case HAND -> StandingHandEvent.controls(maid);
            case MAID_PAIR -> MaidInteractionEvent.participates(maid);
        };
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SERVER.isEmpty()) return;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        for (UUID id : SERVER.participants()) {
            Lease lease = SERVER.get(id);
            if (lease == null) continue;
            ServerLevel level = server.getLevel(lease.dimension());
            var entity = level == null ? null : level.getEntity(id);
            if (!(entity instanceof EntityMaid maid) || !maid.isAlive() || maid.isRemoved() || !live(maid, lease.kind())) {
                release(id, lease.token());
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void tracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof EntityMaid maid && event.getEntity() instanceof ServerPlayer player) {
            Lease lease = SERVER.get(maid.getUUID());
            if (lease != null)
                MoreAnimationNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new InteractionGuardPacket(maid, lease, true));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof EntityMaid maid) {
            MaidAnimationData.forget(maid);
            Lease lease = activeLease(maid);
            if (lease == null) return;
            if (event.getLevel().isClientSide()) CLIENT.remove(maid.getUUID(), lease);
            else release(maid.getUUID(), lease.token());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void stop(ServerStoppingEvent event) {
        SERVER.clear();
    }
}
