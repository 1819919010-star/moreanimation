package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.collision.CollisionContacts;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.BrokenLegEvent;
import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.HugAnimationEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import com.github.JumDa5he.moreanimation.compat.event.TailDragInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.network.GroomingContactPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingInput;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.compat.network.SessionAudience;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeServer;
import com.github.JumDa5he.moreanimation.sack.SackInteractions;
import com.github.tartaricacid.touhoulittlemaid.entity.item.EntityChair;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 坐垫梳理的临时预约和支撑；不写入真正的睡眠状态。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class GroomingSession {
    public static final String ACTION = "moresleep5", RECOVERY = "moreanimation_groom_recovery";
    public static final double SEARCH = 6, FORWARD = .90, RIGHT = .40, SUPPORT = .05;
    public static final float WIDTH = 1.55f, HEIGHT = .50f;
    public static final int PREPARING = 0, PLACING = 1, POSED = 2, WAITING = 4;

    public enum TriggerReason {MANUAL, AUTO_REQUEST}

    public static final int VALIDATION_TICKS = 60, MAX_TICKS = 12000, PRIORITY = 90;
    public static final Map<UUID, GroomingPacket> CLIENT = GroomingView.VIEW;
    private static final Map<UUID, Session> BY_SESSION = new HashMap<>();
    private static final Map<UUID, Session> BY_PLAYER = new HashMap<>();
    private static final Map<UUID, Session> BY_CHAIR = new HashMap<>();
    private static final Map<UUID, Session> SERVER = new HashMap<>();
    private static final Map<UUID, Long> REQUESTS = new HashMap<>();

    private static final class Session {
        final MaidRef ref;
        final GroomingTools tools;
        final UUID id, player, maid, chair;
        final ResourceKey<Level> dimension;
        final Vec3 chairPosition, entry, anchor;
        float yaw;
        final String model;
        final boolean gravity;
        long start, heartbeat;
        int phase;
        float rotation;
        boolean rotationBlocked;
        long lastRotation = -100;
        boolean ready;
        Vec3 exit, goal;

        Session(ServerPlayer p, EntityMaid m, EntityChair c, UUID id) {
            this.id = id;
            ref = new MaidRef(m);
            player = p.getUUID();
            tools = new GroomingTools(id, player, ref);
            maid = m.getUUID();
            chair = c.getUUID();
            dimension = p.level().dimension();
            chairPosition = c.position();
            entry = m.position();
            yaw = p.yBodyRot;
            model = model(m);
            gravity = m.isNoGravity();
            start = heartbeat = p.level().getGameTime();
            // 躯干略偏主人右膝，头部仍朝主人左侧，为第一人称留下刷头和压耳的视线。
            double a = Math.toRadians(yaw);
            anchor = new Vec3(p.getX() - Math.sin(a) * FORWARD, c.getY(), p.getZ() + Math.cos(a) * FORWARD);
            goal = new Vec3(p.getX() - Math.sin(a) * FORWARD - Math.cos(a) * RIGHT, c.getY(), p.getZ() + Math.cos(a) * FORWARD - Math.sin(a) * RIGHT);
        }
    }

    public static String model(EntityMaid m) {
        return m.isYsmModel() ? "ysm:" + m.getYsmModelId() + "#" + m.getYsmModelTexture() : "tlm:" + m.getModelId();
    }

    public static boolean controls(EntityMaid m) {
        return m.level().isClientSide ? CLIENT.containsKey(m.getUUID()) : SERVER.containsKey(m.getUUID()) || AutoGroomRequest.controls(m);
    }

    public static boolean posed(EntityMaid m) {
        if (m.level().isClientSide) {
            var client = CLIENT.get(m.getUUID());
            return client != null && client.phase() >= PLACING;
        }
        var s = SERVER.get(m.getUUID());
        return s != null && s.phase >= PLACING;
    }

    public static boolean playerBusy(UUID id) {
        return BY_PLAYER.containsKey(id);
    }

    private static void hint(ServerPlayer p, String key) {
        p.displayClientMessage(Component.translatable("message.moreanimation.groom." + key), true);
    }

    static boolean safe(ServerPlayer p, EntityMaid m) {
        return p.isAlive() && !p.isSpectator() && m.isAlive() && p.level() == m.level() && p.getUUID().equals(m.getOwnerUUID())
                && !m.isSleeping() && !m.isOrderedToSit() && !m.isMaidInSittingPose() && !m.isPassenger() && !m.isNoAi()
                && m.getTarget() == null && !m.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && !BrokenLegEvent.isMovementSlowed(m) && !MaidAnimationData.isFaceInteractionActive(m)
                && !MaidAnimationData.isTailInteractionActive(m) && !StandingHandEvent.controls(m)
                && !MaidInteractionEvent.isMaidPairParticipant(m) && !HugAnimationEvent.isHandHoldConflict(m)
                && !m.isInWaterOrBubble();
    }

    public static void toggle(ServerPlayer p) {
        long now = p.level().getGameTime();
        Long old = REQUESTS.put(p.getUUID(), now);
        if (old != null && now - old < 10) return;
        var current = BY_PLAYER.get(p.getUUID());
        if (current != null) {
            finish(p.server, current);
            return;
        }
        if (!(p.getVehicle() instanceof EntityChair c) || !c.getModelId().equals("touhou_little_maid:cushion")) {
            hint(p, "chair");
            return;
        }
        if (FaceInteractionEvent.playerBusy(p.getUUID()) || TailDragInteractionEvent.playerBusy(p.getUUID()) || StandingHandEvent.playerBusy(p.getUUID()) || chairBusy(c.getUUID())) {
            hint(p, "busy");
            return;
        }
        var nearby = p.level().getEntitiesOfClass(EntityMaid.class, p.getBoundingBox().inflate(SEARCH), m -> safe(p, m) && !controls(m)
                && p.distanceToSqr(m) <= SEARCH * SEARCH && !MaidInteractionEvent.isMovementControlled(m)
                && MaidAnimationData.activePriority(m) < MaidAnimationData.PRIORITY_INJURED);
        nearby.sort(Comparator.comparingDouble(p::distanceToSqr));
        if (nearby.isEmpty()) {
            hint(p, "no_maid");
            return;
        }
        startGroomingSession(p, nearby.get(0), c, TriggerReason.MANUAL);
    }

    public static boolean chairBusy(UUID id) {
        return BY_CHAIR.containsKey(id);
    }

    public static boolean waiting(EntityMaid m) {
        var s = SERVER.get(m.getUUID());
        return s != null && s.phase == WAITING;
    }

    static boolean waitReady(EntityMaid m) {
        var s = SERVER.get(m.getUUID());
        return s != null && s.phase == WAITING && s.ready;
    }

    static void cancelPreparing(EntityMaid m) {
        var s = SERVER.get(m.getUUID());
        if (s != null && s.phase < 2) finish(m.getServer(), s);
    }

    static void cancelWaiting(EntityMaid m) {
        var s = SERVER.get(m.getUUID());
        if (s != null && s.phase == WAITING) finish(m.getServer(), s);
    }

    /**
     * 自动和手动只在选目标上不同，建立后共用同一验证、摆位和退出流程。
     */
    public static boolean startGroomingSession(ServerPlayer p, EntityMaid m, EntityChair c, TriggerReason reason) {
        if (p.getVehicle() != c || !c.getModelId().equals("touhou_little_maid:cushion") || !safe(p, m) || p.distanceToSqr(m) > SEARCH * SEARCH
                || playerBusy(p.getUUID()) || chairBusy(c.getUUID()) || FaceInteractionEvent.playerBusy(p.getUUID())
                || TailDragInteractionEvent.playerBusy(p.getUUID()) || StandingHandEvent.playerBusy(p.getUUID()))
            return false;
        boolean automatic = reason == TriggerReason.AUTO_REQUEST;
        if (InteractionAnimationGuard.playerBusy(p.getUUID())) return false;
        if (automatic) {
            if (!waiting(m)) return false;
        } else if (controls(m) || MaidAnimationData.activePriority(m) >= MaidAnimationData.PRIORITY_INJURED)
            return false;
        Vec3 exit = findExit(m, m.position());
        if (exit == null) {
            hint(p, "space");
            return false;
        }
        if (automatic) cancelWaiting(m);
        Session s = new Session(p, m, c, UUID.randomUUID());
        s.exit = exit;
        if (!InteractionAnimationGuard.acquire(m, InteractionAnimationGuard.Kind.GROOMING, s.id, s.player)) {
            hint(p, "busy");
            return false;
        }
        index(s);
        MaidAnimationData.stop(m);
        clear(m);
        sync(s);
        hint(p, "approach");
        return true;
    }

    static boolean beginWaiting(ServerPlayer p, EntityMaid m, EntityChair c, Vec3 target, float facing, UUID token) {
        if (!token.equals(InteractionAnimationGuard.session(m)) || SERVER.containsKey(m.getUUID())) return false;
        if (!safe(p, m) || !empty(m, box(target, WIDTH, HEIGHT)) || !empty(m, m.getBoundingBox().expandTowards(target.subtract(m.position()))))
            return false;
        Session s = new Session(p, m, c, token);
        s.exit = findExit(m, target);
        if (s.exit == null) return false;
        s.phase = WAITING;
        s.yaw = facing - 90;
        s.goal = target;
        index(s);
        m.getPersistentData().putBoolean(RECOVERY, s.gravity);
        m.setNoGravity(true);
        m.refreshDimensions();
        clear(m);
        m.move(MoverType.SELF, target.subtract(m.position()));
        CollisionContacts.rebaseAfterPlacement(m);
        if (m.position().distanceToSqr(target) > .01) {
            finish(p.server, s);
            return false;
        }
        sync(s);
        if (!MaidAnimationData.requestBody(m, ACTION, AutoGroomRequest.WAIT_TICKS + VALIDATION_TICKS + 20, PRIORITY, false)) {
            finish(p.server, s);
            return false;
        }
        afterControls(m);
        return true;
    }

    private static void index(Session session) {
        SERVER.put(session.maid, session);
        BY_SESSION.put(session.id, session);
        if (session.phase != WAITING) {
            BY_PLAYER.put(session.player, session);
            BY_CHAIR.put(session.chair, session);
        }
    }

    private static Session find(ServerPlayer player, UUID id) {
        Session session = BY_SESSION.get(id);
        if (session == null || !session.player.equals(player.getUUID()) || !session.dimension.equals(player.level().dimension())
                || !player.isAlive() || player.isSpectator()) return null;
        EntityMaid maid = session.ref.resolve(player.level());
        if (maid == null || !session.id.equals(InteractionAnimationGuard.session(maid))) return null;
        if (session.phase == WAITING) return AutoGroomRequest.controls(maid) && safe(player, maid) ? session : null;
        return valid(session, player, maid) ? session : null;
    }

    private static boolean valid(Session session, ServerPlayer player, EntityMaid maid) {
        return session.ref.matches(maid) && session.player.equals(player.getUUID())
                && session.id.equals(InteractionAnimationGuard.session(maid)) && safe(player, maid)
                && maid.distanceToSqr(player) <= 49 && session.model.equals(model(maid))
                && player.getVehicle() instanceof EntityChair chair && session.chair.equals(chair.getUUID())
                && chair.getModelId().equals("touhou_little_maid:cushion")
                && chair.position().distanceToSqr(session.chairPosition) <= .01;
    }

    public static boolean hasTool(Player p, Item item) {
        if (p == null) return false;
        var inventory = p.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) if (inventory.getItem(i).is(item)) return true;
        return false;
    }

    public static boolean hasBrush(ServerPlayer p) {
        return hasTool(p, ModItems.GROOMING_BRUSH.get());
    }

    public static void input(ServerPlayer player, GroomingInput input) {
        if (input.kind() == GroomingInput.TOGGLE) {
            toggle(player);
            return;
        }
        Session session = find(player, input.session());
        if (session == null) return;
        if (input.kind() == GroomingInput.EXIT || input.kind() == GroomingInput.MODEL_UNAVAILABLE) {
            if (input.kind() == GroomingInput.MODEL_UNAVAILABLE) hint(player, "model");
            if (session.phase == WAITING) AutoGroomRequest.cancel(player.serverLevel(), session.maid);
            else finish(player.server, session);
            return;
        }
        if (input.revision() != session.tools.revision()) return;
        session.heartbeat = player.level().getGameTime();
        if (input.kind() == GroomingInput.READY) session.ready = true;
        if (session.phase == WAITING) return;
        if (input.kind() == GroomingInput.SELECT_TOOL) session.tools.select(input);
        if (session.phase != POSED) return;
        switch (input.kind()) {
            case GroomingInput.FLIP -> flip(player, session);
            case GroomingInput.BEGIN_ROTATION, GroomingInput.ROTATE -> rotate(player, session, input);
            case GroomingInput.STROKE -> session.tools.stroke(player, input, session.heartbeat);
            case GroomingInput.DRAG, GroomingInput.RELEASE, GroomingInput.PIN ->
                    session.tools.tail(input, session.heartbeat);
        }
    }

    private static Session brushSession(ServerPlayer player, UUID id, int revision) {
        Session session = find(player, id);
        return session != null && session.tools.revision() == revision && session.phase == POSED ? session : null;
    }

    public static void parts(ServerPlayer player, GroomingPartsPacket packet) {
        var session = brushSession(player, packet.session(), packet.revision());
        if (session != null) session.tools.register(packet);
    }

    public static void contact(ServerPlayer player, GroomingContactPacket packet) {
        var session = brushSession(player, packet.session(), packet.revision());
        if (session == null) return;
        var maid = session.ref.resolve(player.level());
        if (maid == null) return;
        session.tools.contact(player, maid, packet);
        if (!maid.isAlive()) finish(player.server, session);
    }

    private static void flip(ServerPlayer p, Session s) {
        rotateTo(p, s, (s.rotation + 180) % 360);
    }

    private static void rotate(ServerPlayer p, Session s, GroomingInput b) {
        if (b.kind() == GroomingInput.ROTATE && (b.x() < 0 || b.x() >= 360)) return;
        if (!s.tools.advance(b)) return;
        if (b.kind() == GroomingInput.BEGIN_ROTATION) {
            s.tools.invalidate();
            s.rotationBlocked = false;
            sync(s);
            return;
        }
        rotateTo(p, s, b.x());
    }

    /**
     * 从会话原始前膝锚点计算绝对角度，翻转仅是加一百八十度的快捷入口。
     */
    static Vec3 rotatedGoal(Vec3 anchor, float yaw, float rotation, double y) {
        double a = Math.toRadians(yaw + rotation);
        Vec3 offset = new Vec3(-Math.cos(a) * RIGHT, 0, -Math.sin(a) * RIGHT);
        return new Vec3(anchor.x + offset.x, y, anchor.z + offset.z);
    }

    private static void rotateTo(ServerPlayer p, Session s, float angle) {
        long now = p.level().getGameTime();
        if (s.phase != POSED || now - s.lastRotation < 2) {
            sync(s);
            return;
        }
        if (!(p.serverLevel().getEntity(s.maid) instanceof EntityMaid m) || !safe(p, m) || p.getVehicle() == null || !p.getVehicle().getUUID().equals(s.chair))
            return;
        s.lastRotation = now;
        s.tools.invalidate();
        s.rotationBlocked = false;
        Vec3 target = rotatedGoal(s.anchor, s.yaw, angle, s.goal.y), delta = target.subtract(m.position());
        float sweep = Mth.wrapDegrees(angle - s.rotation);
        int steps = Math.max(1, (int) Math.ceil(Math.abs(sweep) / 10));
        boolean safe = rotationSpace(m, m.getBoundingBox().expandTowards(delta)) && findExit(m, target) != null;
        for (int i = 1; i <= steps && safe; i++)
            safe = rotationSpace(m, box(rotatedGoal(s.anchor, s.yaw, s.rotation + sweep * i / steps, s.goal.y), WIDTH, HEIGHT));
        if (!safe) {
            s.rotationBlocked = true;
            hint(p, "rotation_blocked");
            sync(s);
            return;
        }
        m.move(MoverType.SELF, delta);
        CollisionContacts.rebaseAfterPlacement(m);
        if (m.position().distanceToSqr(target) > .001) {
            finish(p.server, s);
            return;
        }
        s.goal = target;
        s.rotation = angle;
        afterControls(m);
        sync(s);
    }

    private static boolean rotationSpace(EntityMaid m, AABB area) {
        if (!empty(m, area)) return false;
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ), BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
            var block = m.level().getBlockState(pos);
            if (!block.getFluidState().isEmpty() || block.is(BlockTags.FIRE) || block.is(Blocks.POWDER_SNOW))
                return false;
        }
        return true;
    }

    static void clear(EntityMaid m) {
        m.getNavigation().stop();
        m.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        m.getBrain().eraseMemory(MemoryModuleType.LOOK_TARGET);
        m.getBrain().eraseMemory(MemoryModuleType.PATH);
    }

    public static void afterControls(EntityMaid m) {
        Session s = SERVER.get(m.getUUID());
        if (s == null || s.phase == PREPARING) return;
        clear(m);
        m.getMoveControl().setWantedPosition(m.getX(), m.getY(), m.getZ(), 0);
        m.setZza(0);
        m.setXxa(0);
        m.setSpeed(0);
        m.setJumping(false);
        m.setDeltaMovement(Vec3.ZERO);
        m.fallDistance = 0;
        float yaw = s.yaw + 90 + s.rotation;
        m.setYRot(yaw);
        m.setYBodyRot(yaw);
        m.setYHeadRot(yaw);
        m.setXRot(0);
    }

    static AABB box(Vec3 v, float width, float height) {
        return new AABB(v.x - width / 2, v.y, v.z - width / 2, v.x + width / 2, v.y + height, v.z + width / 2);
    }

    static boolean empty(EntityMaid m, AABB a) {
        return !m.level().getBlockCollisions(m, a).iterator().hasNext();
    }

    static Vec3 findExit(EntityMaid m, Vec3 around) {
        var d = m.getType().getDimensions();
        for (int radius = 0; radius <= 3; radius++)
            for (int x = -radius; x <= radius; x++)
                for (int z = -radius; z <= radius; z++) {
                    if (radius > 0 && Math.abs(x) != radius && Math.abs(z) != radius) continue;
                    // 取脚下实际碰撞面，半砖和台阶不会被当作整格落脚点。
                    Vec3 probe = around.add(x * .65, .5, z * .65);
                    var floor = m.level().clip(new ClipContext(probe, probe.add(0, -2.5, 0),
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, m));
                    if (floor.getType() == HitResult.Type.MISS) continue;
                    Vec3 v = new Vec3(probe.x, floor.getLocation().y + .001, probe.z);
                    AABB a = box(v, d.width(), d.height());
                    if (m.level().noCollision(m, a) && !empty(m, a.move(0, -.12, 0))) return v;
                }
        return null;
    }

    private static GroomingPacket packet(Session s, int phase) {
        return new GroomingPacket(s.id, s.player, s.ref, s.chair, phase, s.tools.revision(), s.rotation, s.rotationBlocked, s.start, s.yaw, s.model, s.goal, s.tools.progress());
    }

    private static void sync(Session s) {
        SessionAudience.send(s.ref, s.player, packet(s, s.phase));
    }

    private static void finish(MinecraftServer server, Session s) {
        if (!SERVER.remove(s.maid, s)) return;
        BY_SESSION.remove(s.id, s);
        BY_PLAYER.remove(s.player, s);
        BY_CHAIR.remove(s.chair, s);
        try {
            var level = server.getLevel(s.dimension);
            if (level != null && level.getEntity(s.maid) instanceof EntityMaid maid && maid.getId() == s.ref.id()) {
                releasePose(maid, s);
            }
        } finally {
            try {
                InteractionAnimationGuard.release(s.maid, s.id);
            } finally {
                SessionAudience.send(s.ref, s.player, packet(s, -1));
            }
        }
    }

    /**
     * 即使其他模组在移动回调中中断，仍然归还重力和控制权。
     */
    private static void releasePose(EntityMaid maid, Session s) {
        try {
            if (s.phase != WAITING) AutoGroomRequest.groomingFinished(maid);
            clear(maid);
            maid.setDeltaMovement(Vec3.ZERO);
            maid.setZza(0);
            maid.setXxa(0);
            if (s.phase < PLACING) return;
            Vec3 exit = findExit(maid, maid.position());
            if (exit == null) exit = findExit(maid, s.exit);
            if (exit == null) exit = findExit(maid, s.entry);
            if (exit != null && exit.distanceTo(maid.position()) < 4) {
                Vec3 step = exit.subtract(maid.position());
                if (empty(maid, maid.getBoundingBox().expandTowards(step))) maid.move(MoverType.SELF, step);
            }
            CollisionContacts.rebaseAfterPlacement(maid);
        } finally {
            if (s.phase >= PLACING) {
                maid.setNoGravity(s.gravity);
                maid.getPersistentData().remove(RECOVERY);
                maid.refreshDimensions();
            }
            if (ACTION.equals(MaidAnimationData.activeAction(maid))) MaidAnimationData.stop(maid);
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post e) {
        if (SERVER.isEmpty()) return;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        for (Session s : new ArrayList<>(SERVER.values())) {
            var level = server.getLevel(s.dimension);
            var p = server.getPlayerList().getPlayer(s.player);
            if (s.phase == WAITING) {
                if (level == null || p == null || !(level.getEntity(s.maid) instanceof EntityMaid m) || !AutoGroomRequest.controls(m) || !safe(p, m)) {
                    if (level != null) AutoGroomRequest.cancel(level, s.maid);
                    finish(server, s);
                    continue;
                }
                afterControls(m);
                if (level.getGameTime() % 20 == 0) sync(s);
                continue;
            }
            EntityMaid m = s.ref.resolve(level);
            if (m == null || p == null || !valid(s, p, m)) {
                finish(server, s);
                continue;
            }
            EntityChair c = (EntityChair) p.getVehicle();
            long now = level.getGameTime(), age = now - s.start;
            if (now - s.heartbeat > 200 || age > MAX_TICKS) {
                finish(server, s);
                continue;
            }
            if (s.phase == PREPARING) {
                if (age > VALIDATION_TICKS) {
                    hint(p, s.ready ? "unreachable" : "model");
                    finish(server, s);
                    continue;
                }
                if (!s.ready) continue;
                if (m.onGround()) {
                    Vec3 target = s.goal.add(0, c.getMountedHeight() + SUPPORT, 0);
                    if (!empty(m, box(target, WIDTH, HEIGHT)) || !empty(m, m.getBoundingBox().expandTowards(target.subtract(m.position())))) {
                        hint(p, "space");
                        finish(server, s);
                        continue;
                    }
                    s.exit = findExit(m, s.goal);
                    if (s.exit == null) {
                        hint(p, "space");
                        finish(server, s);
                        continue;
                    }
                    s.phase = PLACING;
                    s.goal = target;
                    m.getPersistentData().putBoolean(RECOVERY, s.gravity);
                    m.setNoGravity(true);
                    m.refreshDimensions();
                    clear(m);
                    sync(s);
                    // 与玩脸、玩尾巴相同的直接摆位体验；实际实体仅沿已检查的无阻挡空间移动一次。
                    m.move(MoverType.SELF, target.subtract(m.position()));
                    CollisionContacts.rebaseAfterPlacement(m);
                    if (m.position().distanceToSqr(target) > .01) {
                        hint(p, "space");
                        finish(server, s);
                        continue;
                    }
                    if (!MaidAnimationData.requestBody(m, ACTION, MAX_TICKS + 20, PRIORITY, false)) {
                        finish(server, s);
                        continue;
                    }
                    s.phase = POSED;
                    afterControls(m);
                    sync(s);
                    AutoGroomRequest.onStarted(p, m, c);
                }
            } else {
                afterControls(m);
                if (m.position().distanceToSqr(s.goal) > .09 || !ACTION.equals(MaidAnimationData.activeAction(m))) {
                    finish(server, s);
                    continue;
                }
            }
            if (s.phase == POSED) s.tools.tick(p, m, now);
            if (SERVER.containsKey(s.maid) && now % 20 == 0) sync(s);
        }
    }

    @SubscribeEvent
    public static void size(EntityEvent.Size e) {
        if (e.getEntity() instanceof EntityMaid m && posed(m)) {
            e.setNewSize(EntityDimensions.fixed(WIDTH, HEIGHT).withEyeHeight(.25f));
        }
    }

    public static void cancel(Entity entity) {
        if (entity.getServer() == null || SERVER.isEmpty()) return;
        UUID id = entity.getUUID();
        Session s = entity instanceof EntityMaid ? SERVER.get(id)
                : entity instanceof ServerPlayer ? BY_PLAYER.get(id) : BY_CHAIR.get(id);
        if (s == null || !s.dimension.equals(entity.level().dimension())) return;
        if (entity instanceof EntityMaid maid && !s.ref.matches(maid)) return;
        finish(entity.getServer(), s);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void hit(LivingIncomingDamageEvent e) {
        if (e.getEntity().level().isClientSide()) return;
        if (e.getEntity() instanceof EntityMaid maid && FaceCakeServer.isAttachmentDamage(maid, e.getSource())) return;
        var s = SERVER.get(e.getEntity().getUUID());
        if (s != null && s.tools.caused(e.getSource())) return;
        if (e.getEntity() instanceof EntityMaid m) AutoGroomRequest.attacked(m, e.getSource().getEntity());
        cancel(e.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void attack(AttackEntityEvent e) {
        if (e.getEntity().level().isClientSide()) return;
        if (SackInteractions.isPackingAttack(e)) return;
        if (e.getTarget() instanceof EntityMaid m) AutoGroomRequest.attacked(m, e.getEntity());
        cancel(e.getEntity());
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent e) {
        if (!e.getLevel().isClientSide()) cancel(e.getEntity());
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        cancel(e.getEntity());
        REQUESTS.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent e) {
        for (var s : new ArrayList<>(SERVER.values())) finish(e.getServer(), s);
        REQUESTS.clear();
    }

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent e) {
        if (!e.getLevel().isClientSide() && e.getEntity() instanceof EntityMaid m && m.getPersistentData().contains(RECOVERY)) {
            m.setNoGravity(m.getPersistentData().getBoolean(RECOVERY));
            m.getPersistentData().remove(RECOVERY);
            m.refreshDimensions();
            if (ACTION.equals(MaidAnimationData.activeAction(m))) MaidAnimationData.stop(m);
        }
    }

    public static void syncTracking(ServerPlayer viewer, EntityMaid maid) {
        var session = SERVER.get(maid.getUUID());
        if (session == null || !session.ref.matches(maid)) return;
        PacketDistributor.sendToPlayer(viewer, packet(session, session.phase));
        session.tools.tracking(viewer);
    }
}
