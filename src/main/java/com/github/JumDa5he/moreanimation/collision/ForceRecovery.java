package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 松手后的短期状态。滑动、落稳和叫醒计时互相独立，再次抓取只继承同一实体的坐姿。
 */
final class ForceRecovery {
    private static final int LANDING_TICKS = 100;
    private static final int GLIDE_TICKS = 6;
    private static final int STABLE_TICKS = 5;
    private static final int AWAKE_TICKS = 400;

    static final class Release {
        final RootMotion step = new RootMotion();
        final int expires;
        final int entityId;
        final ResourceKey<Level> dimension;
        final boolean landing;
        final boolean slam;
        Vec3 velocity;
        boolean thrown;
        int stableTicks;

        Release(ActiveForceSession session, int now, boolean landing) {
            this.landing = landing;
            dimension = session.dimension;
            entityId = session.targetId;
            velocity = landing ? Vec3.ZERO : session.rootVelocity;
            expires = now + (landing ? LANDING_TICKS : GLIDE_TICKS);
            thrown = landing && session.lift != null && session.lift.thrown;
            slam = thrown && session.lift.slamming();
        }

        boolean matches(EntityMaid maid) {
            return entityId == maid.getId() && dimension.equals(maid.level().dimension());
        }

        boolean settled(MinecraftServer server, UUID target) {
            if (landing) {
                var level = server.getLevel(dimension);
                if (level == null || !(level.getEntity(target) instanceof EntityMaid maid)
                        || !matches(maid) || !maid.isAlive() || maid.isPassenger() || maid.isSleeping()
                        || maid.isInWaterOrBubble() || maid.isInLava() || ForceMovement.protectedMovement(maid))
                    return true;
                stableTicks = SustainedForceMath.supported(maid) ? stableTicks + 1 : 0;
                if (stableTicks >= STABLE_TICKS) {
                    LiftSeat.restore(maid);
                    return true;
                }
            }
            return server.getTickCount() >= expires;
        }
    }

    private final Map<UUID, Release> pending = new HashMap<>();
    private final Map<UUID, Long> awakeUntil = new HashMap<>();

    boolean idle() {
        return pending.isEmpty();
    }

    void begin(MinecraftServer server, ActiveForceSession session, EntityMaid maid, boolean soften) {
        if (!maid.isAlive() || maid.isRemoved()) return;
        var lift = session.lift;
        if (lift != null && lift.woken()) {
            awakeUntil.put(session.target, maid.level().getGameTime() + AWAKE_TICKS);
        }
        boolean landing = LiftSeat.pending(maid) || lift != null && lift.carrying;
        if (landing || soften && ForceMovement.rootAllowed(maid) && session.rootVelocity.horizontalDistanceSqr() > .000002) {
            pending.put(session.target, new Release(session, server.getTickCount(), landing));
        }
    }

    void retake(ActiveForceSession session) {
        pending.remove(session.target);
    }

    Release get(EntityMaid maid) {
        var release = pending.get(maid.getUUID());
        return release != null && release.matches(maid) ? release : null;
    }

    void finishGlide(EntityMaid maid, Release release) {
        if (!release.landing) pending.remove(maid.getUUID(), release);
    }

    boolean awake(EntityMaid maid) {
        Long until = awakeUntil.get(maid.getUUID());
        return until != null && maid.level().getGameTime() < until;
    }

    void expireWakefulness(MinecraftServer server) {
        if (awakeUntil.isEmpty() || server.getTickCount() % 100 != 0) return;
        long now = server.overworld().getGameTime();
        awakeUntil.values().removeIf(expiry -> expiry <= now);
    }

    void tick(MinecraftServer server) {
        if (!idle()) pending.entrySet().removeIf(entry -> entry.getValue().settled(server, entry.getKey()));
    }

    void forget(EntityMaid maid) {
        if (get(maid) != null) pending.remove(maid.getUUID());
        awakeUntil.remove(maid.getUUID());
    }

    void clear() {
        pending.clear();
        awakeUntil.clear();
    }
}
