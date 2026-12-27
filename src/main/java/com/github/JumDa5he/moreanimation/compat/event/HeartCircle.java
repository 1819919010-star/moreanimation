package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.animation.StandingHandRules;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 只在双手比心时寻找目标。服务端决定走位、停步和退出，客户端在真实骨架上对齐脸。 */
@EventBusSubscriber(modid = "moreanimation")
public final class HeartCircle {
    public static final double STAND = .99;
    private static final double ENTER = 2, EXIT = 2.6;
    private static final Map<UUID, HeartCircle> PAIRS = new HashMap<>();
    private final MaidRef target;
    private final UUID owner, token = UUID.randomUUID();
    private final long start;
    private Vec3 goal;
    private float facing;
    private boolean settled;

    private HeartCircle(ServerPlayer player, EntityMaid maid, Vec3 goal) {
        this.target = new MaidRef(maid);
        this.owner = player.getUUID();
        this.start = player.level().getGameTime();
        this.goal = goal;
        facing = player.getYRot() + 180;
    }

    public static boolean controls(EntityMaid maid) {
        return maid.level().isClientSide() ? InteractionAnimationGuard.type(maid) == InteractionAnimationGuard.Kind.HEART
                : !PAIRS.isEmpty() && PAIRS.containsKey(maid.getUUID());
    }

    private static HeartCircle session(ServerPlayer player) {
        if (PAIRS.isEmpty()) return null;
        var pair = PAIRS.get(InteractionAnimationGuard.participant(player.getUUID()));
        return pair != null && pair.owner.equals(player.getUUID()) ? pair : null;
    }

    public static boolean active(ServerPlayer player) {
        return session(player) != null;
    }

    private static boolean available(ServerPlayer player, EntityMaid maid) {
        return maid.isOwnedBy(player) && InteractionAnimationGuard.canAcquire(maid)
                && !maid.isPassenger() && !maid.isVehicle() && !maid.isNoAi() && !maid.guiOpening
                && !maid.isInvisibleTo(player) && !maid.isInWaterOrBubble() && maid.hurtTime == 0
                && !maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && !SustainedForceSessions.controlled(maid) && !BrokenLegEvent.isMovementSlowed(maid)
                && Math.abs(player.getY() - maid.getY()) <= .58 && player.hasLineOfSight(maid);
    }

    public static void tick(ServerPlayer player, long elapsed) {
        var pair = session(player);
        if (player.isPassenger() || player.isUsingItem() || player.isInWaterOrBubble()) {
            if (pair != null) stop(player);
            return;
        }
        if (pair != null) {
            var maid = pair.target.resolve(player.level());
            if (maid == null || !pair.token.equals(InteractionAnimationGuard.session(maid))
                    || player.distanceToSqr(maid) > EXIT * EXIT || !available(player, maid)
                    || !pair.settled && player.level().getGameTime() - pair.start > 52) {
                pair.finish(maid);
                return;
            }
            if (!pair.settled) {
                Vec3 next = player.position().add(forward(player).scale(STAND));
                if (next.distanceToSqr(pair.goal) > .0016) {
                    if (!clearPath(maid, next)) {
                        pair.finish(maid);
                        return;
                    }
                    pair.goal = next;
                }
                pair.facing = player.getYRot() + 180;
            } else {
                // 已站稳后只转身看主人，脚不追着每一次视角抖动跑。
                pair.facing = (float) Math.toDegrees(Math.atan2(maid.getX() - player.getX(), player.getZ() - maid.getZ()));
            }
            return;
        }
        if (elapsed % 4 != 0 || InteractionAnimationGuard.playerBusy(player.getUUID())) return;
        Vec3 forward = forward(player);
        Vec3 goal = player.position().add(forward.scale(STAND));
        EntityMaid best = null;
        double bestScore = Double.MAX_VALUE;
        for (var maid : player.level().getEntitiesOfClass(EntityMaid.class, player.getBoundingBox().inflate(ENTER))) {
            var delta = maid.position().subtract(player.position());
            if (delta.lengthSqr() > ENTER * ENTER || delta.dot(forward) <= 0
                    || !available(player, maid) || !maid.onGround() || InteractionAnimationGuard.protectedMaid(maid)
                    || MaidInteractionEvent.isMovementControlled(maid)
                    || MaidAnimationData.activePriority(maid) >= MaidAnimationData.PRIORITY_INTERACTION) continue;
            double score = delta.lengthSqr() + 2 * delta.cross(forward).lengthSqr();
            if (score < bestScore && clearPath(maid, goal)) {
                best = maid;
                bestScore = score;
            }
        }
        if (best == null) return;
        pair = new HeartCircle(player, best, goal);
        if (!InteractionAnimationGuard.acquire(best, InteractionAnimationGuard.Kind.HEART, pair.token, pair.owner)) return;
        PAIRS.put(best.getUUID(), pair);
        MaidInteractionEvent.beginControl(best);
        best.setInSittingPose(false);
        best.getBrain().eraseMemory(MemoryModuleType.LOOK_TARGET);
    }

    private static Vec3 forward(ServerPlayer player) {
        double yaw = Math.toRadians(player.getYRot());
        return new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    /** 两格内走小步直线，遇墙或悬空不吸附，也不跨越门和台阶瞬移。 */
    private static boolean clearPath(EntityMaid maid, Vec3 goal) {
        Vec3 d = goal.subtract(maid.position());
        if (maid.level().getBlockCollisions(maid, maid.getBoundingBox().expandTowards(d.x, 0, d.z)).iterator().hasNext())
            return false;
        return StandingHandEvent.supported(maid, d, d.horizontalDistance());
    }

    /** 在导航和转向控制器之后写入本次移动输入，仍由原版移动和重力消耗。 */
    public static void afterControls(EntityMaid maid) {
        if (PAIRS.isEmpty()) return;
        var s = PAIRS.get(maid.getUUID());
        if (s == null || !s.target.matches(maid)) return;
        float yaw = StandingHandRules.turn(maid.getYRot(), s.facing);
        maid.setYRot(yaw);
        maid.setYHeadRot(yaw);
        maid.setYBodyRot(yaw);
        maid.setXRot(Mth.approachDegrees(maid.getXRot(), -6, 6));
        maid.setJumping(false);
        Vec3 d = s.goal.subtract(maid.position());
        double distance = d.horizontalDistance();
        if (distance < .022 && maid.onGround()) s.settled = true;
        if (s.settled || distance < .001) {
            maid.setSpeed(0);
            maid.setZza(0);
            maid.setXxa(0);
            maid.setDeltaMovement(0, maid.getDeltaMovement().y, 0);
            return;
        }
        double angle = Math.toRadians(yaw);
        double speed = Math.min(maid.getAttributeValue(Attributes.MOVEMENT_SPEED) * .66, distance * .16);
        maid.setSpeed((float) speed);
        maid.setZza((float) StandingHandRules.forward(d.x / distance, d.z / distance, angle));
        maid.setXxa((float) StandingHandRules.strafe(d.x / distance, d.z / distance, angle));
    }

    public static void stop(ServerPlayer player) {
        var s = session(player);
        if (s != null) s.finish(s.target.resolve(player.level()));
    }

    private void finish(EntityMaid maid) {
        if (!PAIRS.remove(target.uuid(), this)) return;
        InteractionAnimationGuard.release(target.uuid(), token);
        if (maid != null && target.matches(maid)) {
            maid.setZza(0);
            maid.setXxa(0);
            maid.getMoveControl().setWantedPosition(maid.getX(), maid.getY(), maid.getZ(), 0);
            MaidInteractionEvent.endControl(maid);
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() || PAIRS.isEmpty()) return;
        if (event.getEntity() instanceof EntityMaid maid) {
            var s = PAIRS.get(maid.getUUID());
            if (s != null && s.target.matches(maid)) s.finish(maid);
        }
    }

    @SubscribeEvent
    public static void shutdown(ServerStoppingEvent event) {
        var server = event.getServer();
        for (var s : java.util.List.copyOf(PAIRS.values())) {
            var player = server.getPlayerList().getPlayer(s.owner);
            s.finish(player == null ? null : s.target.resolve(player.level()));
        }
    }
}
