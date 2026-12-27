package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.animation.StandingHandAnimations;
import com.github.JumDa5he.moreanimation.compat.animation.StandingHandRules;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.compat.network.SessionAudience;
import com.github.JumDa5he.moreanimation.compat.network.StandingHandStatePacket;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeServer;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.sack.SackInteractions;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = "moreanimation")
public final class StandingHandEvent {
    public enum Phase {APPROACH, START, HOLD, END}

    public static final int START_TICKS = MaidAnimationData.duration(StandingHandAnimations.START);
    public static final int HOLD_TICKS = MaidAnimationData.duration(StandingHandAnimations.HOLD);
    public static final int END_TICKS = MaidAnimationData.duration(StandingHandAnimations.END);
    public static final int APPROACH_TICKS = 200;
    // 面对面为两侧前臂预留屈肘空间，原版第一人称可以在胸前看见掌面接触。
    public static final double DISTANCE = .93, LATERAL = 0, MAX_REQUEST_DISTANCE = 8;
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private static final class Session {
        final MaidRef ref;
        final UUID id = UUID.randomUUID(), player, maid;
        final ResourceKey<Level> dimension;
        final Vec3 origin;
        final float yaw;
        Phase phase = Phase.APPROACH;
        long since;
        Vec3 maidOrigin;
        boolean aligning, fineApproach;
        int stableTicks, pathFailures;

        Session(ServerPlayer p, EntityMaid m) {
            ref = new MaidRef(m);
            player = p.getUUID();
            maid = m.getUUID();
            dimension = p.level().dimension();
            origin = p.position();
            yaw = p.getYRot();
            since = p.level().getGameTime();
        }
    }

    public static boolean controls(EntityMaid m) {
        return m.level().isClientSide ? InteractionAnimationGuard.type(m) == InteractionAnimationGuard.Kind.HAND
                : SESSIONS.containsKey(m.getUUID());
    }

    public static boolean playerBusy(UUID p) {
        return SESSIONS.containsKey(InteractionAnimationGuard.participant(p));
    }

    public static boolean isStanding(EntityMaid m) {
        Session s = SESSIONS.get(m.getUUID());
        return s != null && (s.aligning || s.phase != Phase.APPROACH);
    }

    public static boolean paired(Entity a, Entity b) {
        EntityMaid m = a instanceof EntityMaid v ? v : b instanceof EntityMaid v ? v : null;
        if (m == null) return false;
        Session s = SESSIONS.get(m.getUUID());
        return s != null && s.player.equals((a == m ? b : a).getUUID());
    }

    private static boolean safe(ServerPlayer p, EntityMaid m) {
        return p.isAlive() && !p.isSpectator() && m.isAlive() && !m.isRemoved() && p.level() == m.level()
                && InteractionAnimationGuard.canAcquire(m)
                && m.isTame() && p.getUUID().equals(m.getOwnerUUID()) && !p.isPassenger() && !m.isPassenger()
                && !p.isSleeping() && !m.isSleeping() && !m.isOrderedToSit() && !m.isMaidInSittingPose() && !m.isNoAi()
                && m.getTarget() == null && !m.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && !BrokenLegEvent.isMovementSlowed(m) && !MaidAnimationData.isFaceInteractionActive(m)
                && !MaidAnimationData.isTailInteractionActive(m) && !HugAnimationEvent.isHandHoldConflict(m)
                && !p.isInWaterOrBubble() && !m.isInWaterOrBubble() && !p.getAbilities().flying;
    }

    public static boolean begin(ServerPlayer p, EntityMaid m) {
        if (controls(m) || playerBusy(p.getUUID()) || GroomingSession.controls(m) || GroomingSession.playerBusy(p.getUUID())) {
            hint(p, "busy");
            return false;
        }
        if (!safe(p, m) || p.distanceToSqr(m) > MAX_REQUEST_DISTANCE * MAX_REQUEST_DISTANCE
                || MaidInteractionEvent.isMovementControlled(m) || !p.onGround()
                || MaidAnimationData.isActive(m) && MaidAnimationData.activePriority(m) >= MaidAnimationData.PRIORITY_INJURED) {
            hint(p, "unavailable");
            return false;
        }
        Session s = new Session(p, m);
        if (!InteractionAnimationGuard.acquire(m,
                InteractionAnimationGuard.Kind.HAND, s.id, p.getUUID())) {
            hint(p, "unavailable");
            return false;
        }
        if (MaidAnimationData.isActive(m)) MaidAnimationData.stop(m);
        SESSIONS.put(m.getUUID(), s);
        clearWalk(m);
        LogUtils.getLogger().debug("站定牵手开始，会话 {}", s.id);
        hint(p, "approaching");
        sync(s);
        return true;
    }

    private static void hint(ServerPlayer p, String key) {
        p.displayClientMessage(Component.translatable("message.moreanimation.standing_hand." + key), true);
    }

    public static void cancelRequest(ServerPlayer p, UUID id) {
        var s = SESSIONS.get(InteractionAnimationGuard.participant(p.getUUID()));
        if (s != null && s.id.equals(id)) {
            hint(p, "unsupported");
            finish(p.server, s);
            return;
        }
    }

    private static Vec3 target(Session s) {
        double y = Math.toRadians(s.yaw);
        return s.origin.add(-Math.sin(y) * DISTANCE + Math.cos(y) * LATERAL, 0, Math.cos(y) * DISTANCE + Math.sin(y) * LATERAL);
    }

    private static void clearWalk(EntityMaid m) {
        m.getNavigation().stop();
        m.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        m.getBrain().eraseMemory(MemoryModuleType.LOOK_TARGET);
        m.getBrain().eraseMemory(MemoryModuleType.PATH);
        m.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
    }

    private static void stopInput(EntityMaid m) {
        clearWalk(m);
        m.getMoveControl().setWantedPosition(m.getX(), m.getY(), m.getZ(), 0);
        m.setZza(0);
        m.setXxa(0);
        m.setSpeed(0);
        m.setJumping(false);
        m.setDeltaMovement(0, m.getDeltaMovement().y, 0);
    }

    private static void face(EntityMaid m, Session s) {
        float yaw = StandingHandRules.turn(m.getYRot(), Mth.wrapDegrees(s.yaw + 180));
        m.setYRot(yaw);
        m.setYBodyRot(yaw);
        m.setYHeadRot(yaw);
        double a = Math.toRadians(yaw);
        m.getLookControl().setLookAt(m.getX() - Math.sin(a), m.getEyeY(), m.getZ() + Math.cos(a), 180, 180);
    }

    // 此入口必须在 MoveControl/LookControl 执行后调用，避免下一步重新写入前进输入。
    public static void afterControls(EntityMaid m) {
        Session s = SESSIONS.get(m.getUUID());
        if (s == null) return;
        if (s.aligning || s.phase != Phase.APPROACH) {
            stopInput(m);
            face(m, s);
        } else if (s.fineApproach) {
            // 末端小步对位保留面向玩家；输入由正常 travel 消费，不直接搬动实体。
            clearWalk(m);
            m.getMoveControl().setWantedPosition(m.getX(), m.getY(), m.getZ(), 0);
            face(m, s);
            Vec3 delta = target(s).subtract(m.position());
            double distance = delta.horizontalDistance();
            float error = Mth.wrapDegrees(m.getYRot() - s.yaw - 180);
            double speed = StandingHandRules.approachSpeed(distance, error);
            if (speed == 0) {
                stopInput(m);
                return;
            }
            double yaw = Math.toRadians(m.getYRot());
            m.setSpeed((float) (StandingHandRules.inputSpeed(distance, m.getAttributeValue(Attributes.MOVEMENT_SPEED))));
            m.setZza((float) StandingHandRules.forward(delta.x / distance, delta.z / distance, yaw));
            m.setXxa((float) StandingHandRules.strafe(delta.x / distance, delta.z / distance, yaw));
        }
    }

    public static String action(int phase) {
        return switch (phase) {
            case 1 -> StandingHandAnimations.START;
            case 2 -> StandingHandAnimations.HOLD;
            case 3 -> StandingHandAnimations.END;
            default -> "";
        };
    }

    private static int duration(Phase p) {
        return switch (p) {
            case APPROACH -> APPROACH_TICKS;
            case START -> START_TICKS;
            case HOLD -> HOLD_TICKS;
            case END -> END_TICKS;
        };
    }

    private static void phase(ServerPlayer p, EntityMaid m, Session s, Phase next) {
        LogUtils.getLogger().debug("站定牵手阶段变化，会话 {}，阶段 {}", s.id, next);
        s.phase = next;
        s.since = m.level().getGameTime();
        if (!MaidAnimationData.requestBody(m, action(next.ordinal()), duration(next) + 2, StandingHandAnimations.PRIORITY, false)) {
            abort(p, s, "动作发布失败");
            return;
        }
        if (next == Phase.START) say(m, "hold", 4);
        sync(s);
    }

    private static void say(EntityMaid maid, String kind, int count) {
        maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.standing_hand." + kind + "." + (maid.getRandom().nextInt(count) + 1));
    }

    private static StandingHandStatePacket packet(Session s, int phase) {
        return new StandingHandStatePacket(s.id, s.player, s.ref, phase, s.since, s.yaw);
    }

    private static void sync(Session s) {
        SessionAudience.send(s.ref, s.player, packet(s, s.phase.ordinal()));
    }

    private static void abort(ServerPlayer player, Session session, String reason) {
        hint(player, "interrupted");
        LogUtils.getLogger().debug("站定牵手中断，阶段 {}，原因 {}", session.phase, reason);
        finish(player.server, session);
    }

    private static void finish(MinecraftServer server, Session s) {
        if (!SESSIONS.remove(s.maid, s)) return;
        InteractionAnimationGuard.release(s.maid, s.id);
        ServerLevel level = server.getLevel(s.dimension);
        if (level != null && level.getEntity(s.maid) instanceof EntityMaid m) {
            clearWalk(m);
            m.getMoveControl().setWantedPosition(m.getX(), m.getY(), m.getZ(), 0);
            m.setZza(0);
            m.setXxa(0);
            if (StandingHandAnimations.FRONT_ACTIONS.contains(MaidAnimationData.activeAction(m))) {
                MaidAnimationData.stop(m);
            }
        }
        SessionAudience.send(s.ref, s.player, packet(s, -1));
    }

    private static void approach(ServerPlayer p, EntityMaid m, Session s, long elapsed) {
        Vec3 goal = target(s), delta = goal.subtract(m.position());
        double distance = delta.horizontalDistance();
        if (elapsed > APPROACH_TICKS) {
            hint(p, "unreachable");
            finish(p.server, s);
            return;
        }
        boolean sameHeight = Math.abs(delta.y) <= .3;
        if (sameHeight && distance <= StandingHandRules.ARRIVAL && !s.aligning) {
            s.aligning = true;
            s.stableTicks = 0;
            stopInput(m);
        }
        if (s.aligning) {
            if (!sameHeight || distance > StandingHandRules.ALIGN_EXIT) {
                s.aligning = false;
                s.stableTicks = 0;
                return;
            }
            stopInput(m);
            face(m, s);
            if (m.onGround() && m.hasLineOfSight(p) && StandingHandRules.settled(m.getDeltaMovement().horizontalDistanceSqr(), Mth.wrapDegrees(m.getYRot() - s.yaw - 180)))
                s.stableTicks++;
            else s.stableTicks = 0;
            if (s.stableTicks >= StandingHandRules.SETTLE_TICKS) {
                s.maidOrigin = m.position();
                phase(p, m, s, Phase.START);
            }
            return;
        }
        // 近距离不再让方块寻路反复追逐同一个格子；只在脚下通路无方块阻挡时小步对位。
        // 寻路将目标取整到方块，离目标约一格时可能直接报告已到达。平地把这段交给小步对位。
        s.fineApproach = distance <= 2.25 && Math.abs(delta.y) < .15
                && !m.level().getBlockCollisions(m, m.getBoundingBox().expandTowards(delta.x, 0, delta.z)).iterator().hasNext()
                && supported(m, delta, distance);
        if (s.fineApproach) {
            s.pathFailures = 0;
            afterControls(m);
        } else if (elapsed % 10 == 0) {
            m.setXxa(0);
            if (m.getNavigation().moveTo(goal.x, goal.y, goal.z, .8)) s.pathFailures = 0;
            else if (++s.pathFailures >= 3) {
                hint(p, "unreachable");
                finish(p.server, s);
            }
        }
    }

    static boolean supported(EntityMaid maid, Vec3 delta, double distance) {
        int steps = (int) Math.ceil(distance / .42);
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps;
            var footprint = maid.getBoundingBox().deflate(.08, 0, .08).move(delta.x * t, -.12, delta.z * t);
            if (!maid.level().getBlockCollisions(maid, footprint).iterator().hasNext()) return false;
        }
        return true;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post e) {

        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        for (Session s : new ArrayList<>(SESSIONS.values())) {
            var level = server.getLevel(s.dimension);
            var p = server.getPlayerList().getPlayer(s.player);
            if (p == null || level == null || !(level.getEntity(s.maid) instanceof EntityMaid m)) {
                finish(server, s);
                continue;
            }
            if (!safe(p, m)) {
                abort(p, s, "安全或互动状态发生变化");
                continue;
            }
            if (p.position().distanceToSqr(s.origin) > .25 * .25 || Math.abs(Mth.wrapDegrees(p.getYRot() - s.yaw)) > 55 || !p.onGround()) {
                hint(p, "moved");
                finish(server, s);
                continue;
            }
            if (m.distanceToSqr(p) > 64) {
                abort(p, s, "超过互动距离");
                continue;
            }
            long elapsed = level.getGameTime() - s.since;
            if (s.phase == Phase.APPROACH) approach(p, m, s, elapsed);
            else {
                if (Math.abs(p.getY() - m.getY()) > .3 || m.position().distanceToSqr(s.maidOrigin) > .25 * .25 || !m.hasLineOfSight(p) || !m.onGround()
                        || !action(s.phase.ordinal()).equals(MaidAnimationData.activeAction(m))) {
                    abort(p, s, "站位或牵手动作被打断");
                    continue;
                }
                afterControls(m);
                if (elapsed >= duration(s.phase)) {
                    if (s.phase == Phase.END) finish(server, s);
                    else phase(p, m, s, Phase.values()[s.phase.ordinal() + 1]);
                }
            }
            if (SESSIONS.containsKey(s.maid) && level.getGameTime() % 20 == 0) sync(s);
        }
    }

    public static void cancel(Entity e, boolean rejected) {
        if (e.getServer() == null) return;
        for (Session s : new ArrayList<>(SESSIONS.values()))
            if (s.player.equals(e.getUUID()) || s.maid.equals(e.getUUID())) {
                var level = e.getServer().getLevel(s.dimension);
                EntityMaid m = level != null && level.getEntity(s.maid) instanceof EntityMaid maid ? maid : null;
                boolean playing = s.phase != Phase.APPROACH;
                // 先解除双方绑定，再单独播放一次甩开，不等动画播完才归还玩家控制。
                finish(e.getServer(), s);
                if (rejected && playing && m != null && m.isAlive() && !m.isRemoved() && !m.isSleeping()
                        && MaidAnimationData.requestBody(m, StandingHandAnimations.REJECTED, MaidAnimationData.duration(StandingHandAnimations.REJECTED), StandingHandAnimations.PRIORITY, false))
                    say(m, "rejected", 4);
            }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void attack(AttackEntityEvent e) {
        if (SackInteractions.isPackingAttack(e)) return;
        if (!e.getEntity().level().isClientSide()) cancel(e.getEntity(), paired(e.getEntity(), e.getTarget()));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void hurt(LivingIncomingDamageEvent e) {
        if (e.getEntity() instanceof EntityMaid maid && FaceCakeServer.isAttachmentDamage(maid, e.getSource())) return;
        if (!e.getEntity().level().isClientSide()) cancel(e.getEntity(), true);
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        cancel(event.maid(), false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) cancel(player, false);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent e) {
        if (!e.getLevel().isClientSide()) cancel(e.getEntity(), false);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        cancel(e.getEntity(), false);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent e) {
        for (Session s : new ArrayList<>(SESSIONS.values())) finish(e.getServer(), s);
    }

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent e) {
        if (!e.getLevel().isClientSide() && e.getEntity() instanceof EntityMaid m) {
            for (String k : List.of("moreanimation_hand_next_check", "moreanimation_hand_check_interval", "moreanimation_hand_expression", "moreanimation_hand_expression_until"))
                m.getPersistentData().remove(k);
            if (StandingHandAnimations.ACTIONS.contains(MaidAnimationData.activeAction(m)))
                MaidAnimationData.clearLocal(m);
        }
    }

    static void syncTracking(ServerPlayer viewer, EntityMaid maid) {
        Session session = SESSIONS.get(maid.getUUID());
        if (session != null && session.ref.matches(maid))
            PacketDistributor.sendToPlayer(viewer, packet(session, session.phase.ordinal()));
    }

    static void syncPartner(ServerPlayer viewer, ServerPlayer partner) {
        var maidId = InteractionAnimationGuard.participant(partner.getUUID());
        Session session = maidId == null ? null : SESSIONS.get(maidId);
        if (session != null && session.player.equals(partner.getUUID()) && session.ref.in(viewer.level()))
            PacketDistributor.sendToPlayer(viewer, packet(session, session.phase.ordinal()));
    }
}
