package com.github.JumDa5he.moreanimation.collision;

import com.github.JumDa5he.moreanimation.api.ForceStatus;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.network.ActivePushPullRequestPacket;
import com.github.JumDa5he.moreanimation.compat.network.ForceSessionSyncPacket;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackFootprint;
import com.github.tartaricacid.touhoulittlemaid.entity.item.EntityChair;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig.*;

/**
 * 两个索引共享同一会话；仅逻辑服务端可以修改。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class SustainedForceSessions {
    private static final Map<UUID, ActiveForceSession> BY_PLAYER = new HashMap<>();
    private static final Map<UUID, ActiveForceSession> BY_MAID = new HashMap<>();
    private static final ForceRecovery RECOVERY = new ForceRecovery();

    private SustainedForceSessions() {
    }

    private static boolean enabled(boolean pull) {
        return SUSTAINED_ENABLED.get() && (pull ? CONTINUOUS_PULL : CONTINUOUS_PUSH).get();
    }

    /**
     * 兼容未提供模型跨度的已有调用，仍走同一套射线和会话校验。
     */
    public static void begin(ServerPlayer player, long requestId, int targetId, UUID target, boolean pull,
                             ActivePushPullTarget.Claim claim) {
        begin(player, requestId, targetId, target, pull, claim, ActivePushPullTarget.Span.NONE);
    }

    public static void begin(ServerPlayer player, long requestId, int targetId, UUID target, boolean pull,
                             ActivePushPullTarget.Claim claim, ActivePushPullTarget.Span span) {
        if (requestId <= 0 || !ActivePushPullRequestPacket.acceptGesture(player, requestId)
                || !enabled(pull) || claim == null || claim.region() == null
                || BY_PLAYER.containsKey(player.getUUID()) || BY_MAID.containsKey(target)) return;
        if (!(player.serverLevel().getEntity(targetId) instanceof EntityMaid maid) || !maid.getUUID().equals(target)
                || !ForceMovement.available(player, maid, claim.region())) return;
        boolean shell = claim.boneId() == SackFootprint.SHELL_HIT;
        var sack = MaidSackState.of(maid);
        if (shell && !sack.active() || !shell && sack.active() && (!sack.open() || claim.region() != HitRegion.HEAD))
            return;
        var view = ForcePressCapture.startView(player, requestId);
        var contact = ForcePressCapture.resolve(player, maid, requestId, claim, pull);
        if (contact == null) return;
        var session = new ActiveForceSession(player, maid, requestId, pull, claim, contact, view, span);
        // 只终止上一次落地缓冲，坐姿意图仍由女仆持有。
        RECOVERY.retake(session);
        BY_PLAYER.put(player.getUUID(), session);
        BY_MAID.put(target, session);
        if (navigationPaused(maid)) maid.getNavigation().stop();
        ForceSessionSyncPacket.send(maid, player, session.publish(session.start));
    }

    public static void update(ServerPlayer player, UUID id, int sequence, Vec3 anchorOffset) {
        update(player, id, sequence, anchorOffset, 0);
    }

    public static void update(ServerPlayer player, UUID id, int sequence, Vec3 anchorOffset, int reachSteps) {
        var s = BY_PLAYER.get(player.getUUID());
        if (s == null || !s.id.equals(id) || !player.serverLevel().dimension().equals(s.dimension)) return;
        if (player.serverLevel().getEntity(s.targetId) instanceof EntityMaid maid && maid.getUUID().equals(s.target)) {
            s.receive(maid, sequence, anchorOffset, reachSteps, maid.level().getGameTime());
        }
    }

    public static void end(ServerPlayer player, UUID id) {
        end(player, id, false);
    }

    public static void end(ServerPlayer player, UUID id, boolean manualRelease) {
        end(player, id, manualRelease, 32);
    }

    public static void end(ServerPlayer player, UUID id, boolean manualRelease, float turnLimit) {
        end(player, id, manualRelease, turnLimit, 0);
    }

    public static void end(ServerPlayer player, UUID id, boolean manualRelease, float turnLimit, float continuousLimit) {
        var s = BY_PLAYER.get(player.getUUID());
        if (s == null || !s.id.equals(id)) return;
        var maid = resolve(player.server, s);
        if (manualRelease && s.lift != null && !s.lift.waiting() && maid != null && player.level() == maid.level()) {
            long now = maid.level().getGameTime();
            if (valid(s, player, maid, now)) s.lift.release(player, maid, s, now, turnLimit, continuousLimit);
        }
        finish(player.server, s, maid, true);
    }

    /**
     * BEGIN 的确认仍在途中时，连接的来源身份和原始手势序号共同标识松开的这一次操作。
     */
    public static void endPending(ServerPlayer player, long requestId) {
        var s = BY_PLAYER.get(player.getUUID());
        if (s != null && s.requestId == requestId) end(player, s.id);
    }

    private static EntityMaid resolve(MinecraftServer server, ActiveForceSession s) {
        var level = server.getLevel(s.dimension);
        return level != null && level.getEntity(s.targetId) instanceof EntityMaid maid
                && maid.getUUID().equals(s.target) ? maid : null;
    }

    private static boolean valid(ActiveForceSession s, ServerPlayer player, EntityMaid maid, long now) {
        if (player == null || !enabled(s.pull) || !ForceMovement.available(player, maid, s.region)
                || s.stamp != ActivePushPullTarget.modelStamp(maid) || s.sack != MaidSackState.of(maid)
                || s.sleeping != maid.isSleeping()
                || s.lift != null && s.lift.carrying && (!ForceMovement.liftAllowed(maid) || ForceMovement.seatedOrSleeping(maid))
                || now < s.start || now - s.heartbeat >= ActiveForceSession.TIMEOUT) return false;
        double reach = SESSION_DISTANCE.get();
        Vec3 eye = player.getEyePosition();
        s.rebase(maid.position());
        if (maid.getBoundingBox().distanceToSqr(eye) > reach * reach) return false;
        boolean paused = s.lift != null && s.lift.waiting();
        if (s.lift == null ? eye.distanceToSqr(s.anchor) > reach * reach
                : !s.lift.checkReach(player, maid, now, eye, s.anchor, reach)) return false;
        // 降落等待与重新接住的第一刻都复查遮挡，不得隔着平台重新受力。
        if (!paused && (s.lift == null || !s.lift.waiting()) && (now - s.start) % 3 != 0) return true;
        // 刚叫醒时，上一帧的卧姿抓点还可能埋在床里。仅在卧姿和起身过渡期把检测终点抬到脚下。
        Vec3 end = s.anchor;
        if (s.lift != null && (s.sleeping || s.lift.woken() && now - s.lift.wokenAt <= 5)
                && end.y < maid.getY() + .025) {
            end = new Vec3(end.x, maid.getY() + .025, end.z);
        }
        var obstacle = maid.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
        if (obstacle.getType() == HitResult.Type.MISS) return true;
        // 贴墙时手腕等抓点可能探出碰撞箱。仅当撞到的表面紧贴女仆，再复查同侧的实体边界。
        // 被整面墙隔开或超距等待时仍须中止，不能透墙拎起。
        var body = maid.getBoundingBox();
        if (s.lift == null || !s.lift.carrying || paused || s.lift.waiting() || !maid.horizontalCollision
                || body.distanceToSqr(obstacle.getLocation()) > .45 * .45) return false;
        // 高举的手可同时越过顶面和侧面，逐轴投影到距手掌最近的碰撞箱内侧。
        var edge = body.deflate(.01);
        var inside = new Vec3(Mth.clamp(end.x, edge.minX, edge.maxX),
                Mth.clamp(end.y, edge.minY, edge.maxY),
                Mth.clamp(end.z, edge.minZ, edge.maxZ));
        return maid.level().clip(new ClipContext(eye, inside, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Pre event) {

        var server = event.getServer();
        GripImpact.tick(server);
        RECOVERY.expireWakefulness(server);
        if (BY_PLAYER.isEmpty() && RECOVERY.idle()) return;
        // 解除坐姿可能触发其他模组的挂载、离场回调。仅推进本刻开始时仍由同一玩家持有的会话。
        for (var s : List.copyOf(BY_PLAYER.values())) {
            if (BY_PLAYER.get(s.source) != s) continue;
            var player = server.getPlayerList().getPlayer(s.source);
            var maid = resolve(server, s);
            long now = maid == null ? 0 : maid.level().getGameTime();
            if (maid == null || !valid(s, player, maid, now)) {
                finish(server, s, maid, false);
            } else {
                s.advance(player, maid, now);
                if (BY_PLAYER.get(s.source) == s && s.shouldPublish(now)) {
                    ForceSessionSyncPacket.send(maid, player, s.publish(now));
                }
            }
        }
        RECOVERY.tick(server);
    }

    private static void finish(MinecraftServer server, ActiveForceSession s, @Nullable EntityMaid maid, boolean soften) {
        if (!BY_PLAYER.remove(s.source, s)) return;
        if (maid == null) maid = resolve(server, s);
        BY_MAID.remove(s.target, s);
        long now = maid == null ? s.lastSync : maid.level().getGameTime();
        var frame = s.frame(now, true);
        var player = server.getPlayerList().getPlayer(s.source);
        if (maid != null) {
            ForceSessionSyncPacket.send(maid, player, frame);
            if (s.expression != null && !maid.isRemoved()) MaidAnimationData.syncExpression(maid);
            RECOVERY.begin(server, s, maid, soften);
        } else if (player != null) ForceSessionSyncPacket.send(player, frame);
    }

    @SubscribeEvent
    public static void mount(EntityMountEvent event) {
        if (event.isMounting() && event.getEntityBeingMounted() instanceof EntityChair
                && event.getEntityMounting() instanceof EntityMaid maid && !maid.level().isClientSide) {
            if (deferPosture(maid)) event.setCanceled(true);
        }
    }

    public static boolean deferPosture(EntityMaid maid) {
        if (maid.level().isClientSide) return false;
        var s = current(maid);
        if (s != null) return LiftSeat.pending(maid) || s.lift != null && s.lift.carrying;
        var release = RECOVERY.get(maid);
        return release != null && release.landing;
    }

    public static boolean deferSleep(EntityMaid maid) {
        if (maid.level().isClientSide) return false;
        if (deferPosture(maid)) return true;
        var s = current(maid);
        if (s != null && s.lift != null && s.lift.woken()) return true;
        return RECOVERY.awake(maid);
    }

    public static boolean navigationPaused(EntityMaid maid) {
        if (maid.level().isClientSide) return false;
        var release = RECOVERY.get(maid);
        // 首次触地到落稳之间仍在缓冲，避免寻路先把女仆带出坐垫。站在非方块实体上时不延长停步。
        boolean landing = release != null && release.landing && (!maid.onGround()
                || release.stableTicks > 0 || SustainedForceMath.supported(maid));
        return (current(maid) != null || landing) && ForceMovement.canPauseNavigation(maid);
    }

    /**
     * AI 控制器运行之后停止自主行走；重力、受击速度和视线仍由游戏更新。
     */
    public static void afterControls(EntityMaid maid) {
        if (!navigationPaused(maid)) return;
        if (!maid.getNavigation().isDone()) maid.getNavigation().stop();
        var control = maid.getMoveControl();
        if (control.hasWanted()) control.setWantedPosition(maid.getX(), maid.getY(), maid.getZ(), 0);
        maid.setZza(0);
        maid.setXxa(0);
        maid.setSpeed(0);
        maid.setJumping(false);
        var s = current(maid);
        if (s != null && s.lift != null && s.lift.carrying && maid.getOwner() instanceof ServerPlayer owner
                && s.source.equals(owner.getUUID())) maid.getLookControl().setLookAt(owner, 22, 18);
    }

    public static Vec3 travel(EntityMaid maid, Vec3 vanilla) {
        if (maid.level().isClientSide || BY_MAID.isEmpty() && RECOVERY.idle()) return vanilla;
        var session = current(maid);
        if (session != null) return session.step.apply(maid, vanilla, session, null, RECOVERY);
        var release = RECOVERY.get(maid);
        return release == null ? vanilla : release.step.apply(maid, vanilla, null, release, RECOVERY);
    }

    public static void afterTravel(EntityMaid maid) {
        if (maid.level().isClientSide || BY_MAID.isEmpty() && RECOVERY.idle()) return;
        var session = current(maid);
        if (session != null) {
            session.step.measure(maid, session, null, RECOVERY);
        } else {
            var release = RECOVERY.get(maid);
            if (release != null) release.step.measure(maid, null, release, RECOVERY);
        }
    }

    @Nullable
    public static MaidAnimationData.ExpressionFrame liftExpression(EntityMaid maid) {
        if (maid.level().isClientSide) return null;
        var reaction = GripImpact.face(maid);
        if (reaction != null) return reaction;
        if (BY_MAID.isEmpty()) return null;
        var s = current(maid);
        return s == null ? null : s.expression;
    }

    @Nullable
    private static ActiveForceSession current(EntityMaid maid) {
        if (maid.level().isClientSide) return null;
        var session = BY_MAID.get(maid.getUUID());
        return session != null && session.targetId == maid.getId()
                && session.dimension.equals(maid.level().dimension()) ? session : null;
    }

    @Nullable
    public static ForceStatus status(EntityMaid maid) {
        var session = current(maid);
        return session == null ? null : new ForceStatus(session.region.name(), session.pull,
                session.lift != null && session.lift.carrying);
    }

    public static boolean playerBusy(ServerPlayer player) {
        return BY_PLAYER.containsKey(player.getUUID());
    }

    public static boolean controlled(EntityMaid maid) {
        return current(maid) != null;
    }

    public static boolean controlsPair(Entity a, Entity b) {
        if (a.level().isClientSide || BY_MAID.isEmpty()) return false;
        EntityMaid maid;
        Entity other;
        if (a instanceof EntityMaid m) {
            maid = m;
            other = b;
        } else if (b instanceof EntityMaid m) {
            maid = m;
            other = a;
        } else return false;
        var session = current(maid);
        return session != null && session.source.equals(other.getUUID());
    }

    public static void syncTracking(ServerPlayer viewer, EntityMaid maid) {
        var session = current(maid);
        if (session != null) ForceSessionSyncPacket.send(viewer, session.frame(maid.level().getGameTime(), false));
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !(e.getEntity() instanceof LivingEntity)) return;
        var entity = e.getEntity();
        if (entity instanceof ServerPlayer p) {
            var s = BY_PLAYER.get(p.getUUID());
            if (s != null) finish(level.getServer(), s, null, false);
        } else if (entity instanceof EntityMaid maid) {
            var s = current(maid);
            if (s != null) finish(level.getServer(), s, maid, false);
            RECOVERY.forget(maid);
            GripImpact.forget(maid);
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppingEvent event) {
        BY_PLAYER.clear();
        BY_MAID.clear();
        RECOVERY.clear();
        GripImpact.clear();
    }
}
