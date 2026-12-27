package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.MaidInteractionEvent;
import com.github.JumDa5he.moreanimation.config.AutoGroomConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.implement.TextChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.info.ServerCustomPackLoader;
import com.github.tartaricacid.touhoulittlemaid.entity.item.EntityChair;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.util.ParseI18n;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 自动请求只管理休息周期、寻路和等待组，正式梳理仍进入原会话。
 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class AutoGroomRequest {
    public static final double SEARCH = 12, OWNER_RANGE = 16, SLOT_RADIUS = 2.2;
    public static final int APPROACH_TICKS = 160, WAIT_TICKS = 1800, SLOTS = 4, STABLE_TICKS = 10;
    private static final Map<UUID, RestState> REST = new HashMap<>();
    private static final Map<UUID, Request> REQUESTS = new HashMap<>();
    private static final Map<UUID, Group> GROUPS = new HashMap<>();

    public enum Phase {IDLE, APPROACHING, WAITING, GROOMING, COOLDOWN}

    public enum Result {GROOMING_COMPLETED, NOT_SELECTED, OWNER_ATTACKED, WAIT_TIMEOUT, PATH_FAILED, CUSHION_INVALID, REST_PERIOD_ENDED, CONFIG_DISABLED, SAFETY_CANCELLED}

    private static final org.apache.logging.log4j.Logger LOG = org.apache.logging.log4j.LogManager.getLogger();

    private static final class RestState {
        final EntityMaid maid;
        boolean inRest;
        long next, eligible, lastFinished = -1, revision = -1;
        Phase phase = Phase.IDLE;

        RestState(EntityMaid m) {
            maid = m;
        }
    }

    private static final class Group {
        final EntityChair chair;
        final UUID owner;
        final Vec3 position;
        final UUID[] slots = new UUID[SLOTS];

        Group(EntityChair c, UUID p) {
            chair = c;
            owner = p;
            position = c.position();
        }

        List<Request> pending() {
            List<Request> result = new ArrayList<>(slots.length);
            for (UUID id : slots) {
                Request request = id == null ? null : REQUESTS.get(id);
                if (request != null && request.group == this) result.add(request);
            }
            return result;
        }

        boolean overlaps(Vec3 goal) {
            for (UUID id : slots) {
                Request other = id == null ? null : REQUESTS.get(id);
                if (other != null && other.goal.distanceToSqr(goal) < 3.3) return true;
            }
            return false;
        }
    }

    private static final class Request {
        final UUID token = UUID.randomUUID();
        final EntityMaid maid;
        final Group group;
        final int slot;
        final Vec3 goal;
        final String model;
        final long start;
        long arrived = -1;
        boolean announced, launching;

        Request(EntityMaid m, Group g, int slot, Vec3 goal) {
            maid = m;
            group = g;
            this.slot = slot;
            this.goal = goal;
            model = GroomingSession.model(m);
            start = m.level().getGameTime();
        }
    }

    public static boolean controls(EntityMaid m) {
        if (m.level().isClientSide) return false;
        var r = REQUESTS.get(m.getUUID());
        return r != null && r.maid == m && !r.launching;
    }

    public static boolean restPeriod(EntityMaid m) {
        return m.getScheduleDetail() == Activity.IDLE;
    }

    private static ServerPlayer owner(EntityMaid m) {
        return m.getOwnerUUID() == null || m.getServer() == null ? null : m.getServer().getPlayerList().getPlayer(m.getOwnerUUID());
    }

    private static boolean base(ServerPlayer p, EntityMaid m) {
        return p != null && GroomingSession.safe(p, m) && m.distanceToSqr(p) <= OWNER_RANGE * OWNER_RANGE;
    }

    private static boolean available(ServerPlayer p, EntityMaid m) {
        return base(p, m) && !GroomingSession.controls(m)
                && !MaidInteractionEvent.isMovementControlled(m) && MaidAnimationData.activePriority(m) < MaidAnimationData.PRIORITY_INTERACTION
                && InteractionAnimationGuard.canAcquire(m);
    }

    private static boolean enabled() {
        return AutoGroomConfig.snapshot().enabled() && AutoGroomConfig.snapshot().chance() > 0;
    }

    public static void serverTick(EntityMaid m) {
        if (!(m.level() instanceof ServerLevel level)) return;
        var state = REST.get(m.getUUID());
        if (state != null && state.maid != m) {
            cancel(state.maid.level() instanceof ServerLevel l ? l : level, m.getUUID());
            REST.remove(m.getUUID());
            state = null;
        }
        if (!m.isAlive() || m.isRemoved()) {
            cancel(level, m.getUUID());
            REST.remove(m.getUUID());
            return;
        }
        if (state == null) {
            state = new RestState(m);
            REST.put(m.getUUID(), state);
        }
        long now = level.getGameTime();
        boolean rest = restPeriod(m);
        var config = AutoGroomConfig.snapshot();
        if (state.revision != config.revision()) {
            long old = state.revision;
            state.revision = config.revision();
            state.next = now + 20 + Math.floorMod(m.getUUID().hashCode(), 41);
            state.eligible = state.lastFinished < 0 ? 0 : state.lastFinished + config.intervalTicks();
            LOG.debug("[auto-groom-reschedule] maid={} oldRevision={} newRevision={} nextCheckIn={}", m.getUUID(), old, state.revision, state.next - now);
        } else if (rest && !state.inRest) state.next = now + 20 + Math.floorMod(m.getUUID().hashCode(), 41);
        state.inRest = rest;
        if (state.phase == Phase.COOLDOWN && now >= state.eligible) state.phase = Phase.IDLE;
        Request r = REQUESTS.get(m.getUUID());
        if (r != null) {
            // 准备阶段仍属于自动请求；进入正式梳理后请求已移除，不再受此开关影响。
            if (r.launching) {
                if (!enabled() || !rest) finish(m, !enabled() ? Result.CONFIG_DISABLED : Result.REST_PERIOD_ENDED);
                else if (!GroomingSession.controls(m)) finish(m, Result.SAFETY_CANCELLED);
                return;
            }
            var p = owner(m);
            var c = r.group.chair;
            if (!enabled() || !rest || !base(p, m) || c.isRemoved() || c.level() != level || c.position().distanceToSqr(r.group.position) > .01
                    || c.distanceToSqr(p) > OWNER_RANGE * OWNER_RANGE || !c.getModelId().equals("touhou_little_maid:cushion")
                    || c.getPassengers().stream().anyMatch(e -> e != p) || !r.model.equals(GroomingSession.model(m))) {
                finish(m, !enabled() ? Result.CONFIG_DISABLED : !rest ? Result.REST_PERIOD_ENDED : c.isRemoved() ? Result.CUSHION_INVALID : Result.SAFETY_CANCELLED);
                return;
            }
            if (r.arrived < 0) {
                if (now - r.start > APPROACH_TICKS) {
                    finish(m, Result.PATH_FAILED);
                    return;
                }
                if (m.distanceToSqr(r.goal) < .30 && m.onGround()) {
                    float facing = (float) Math.toDegrees(Math.atan2(-(c.getX() - r.goal.x), c.getZ() - r.goal.z));
                    if (!GroomingSession.beginWaiting(p, m, c, r.goal, facing, r.token)) {
                        cancel(level, m.getUUID());
                        return;
                    }
                    r.arrived = now;
                    state.phase = Phase.WAITING;
                } else if (now % 20 == 0 || m.getNavigation().isDone())
                    m.getNavigation().moveTo(r.goal.x, r.goal.y, r.goal.z, 1.0);
            } else {
                if (!GroomingSession.waiting(m) || !MaidAnimationData.isActive(m, GroomingSession.ACTION) || m.position().distanceToSqr(r.goal) > .09) {
                    cancel(level, m.getUUID());
                    return;
                }
                if (!r.announced) {
                    if (now - r.arrived > GroomingSession.VALIDATION_TICKS) {
                        cancel(level, m.getUUID());
                        return;
                    }
                    if (now - r.arrived >= STABLE_TICKS) {
                        r.announced = true;
                        r.arrived = now;
                        LOG.info("[auto-groom-request] maid={} cushion={} state=WAITING", m.getUUID(), c.getUUID());
                        var line = Component.translatable("bubble.moreanimation.groom.invite." + (m.getRandom().nextInt(6) + 1));
                        m.getChatBubbleManager().addChatBubble(TextChatBubbleData.type2(line));
                        p.sendSystemMessage(Component.translatable("message.moreanimation.maid_speech", name(m), line));
                    }
                } else if (now - r.arrived >= WAIT_TICKS) finish(m, Result.WAIT_TIMEOUT);
            }
            return;
        }
        if (!rest || !enabled() || state.phase == Phase.GROOMING || now < state.next || now < state.eligible) return;
        state.next = now + config.intervalTicks();
        var p = owner(m);
        if (!available(p, m) || m.getRandom().nextInt(100) >= config.chance()) return;
        if (!attempt(p, m)) finish(m, Result.PATH_FAILED);
    }

    /**
     * 仅在一次合格概率检查时搜索，预约独立位置后用原寻路移动。
     */
    static boolean attempt(ServerPlayer p, EntityMaid m) {
        if (!available(p, m)) return false;
        var chairs = m.level().getEntitiesOfClass(EntityChair.class, m.getBoundingBox().inflate(SEARCH), c -> !c.isRemoved()
                && c.getModelId().equals("touhou_little_maid:cushion") && c.distanceToSqr(m) <= SEARCH * SEARCH && c.distanceToSqr(p) <= OWNER_RANGE * OWNER_RANGE
                && c.getPassengers().stream().allMatch(e -> e == p) && !GroomingSession.chairBusy(c.getUUID()));
        chairs.sort(Comparator.comparingDouble(m::distanceToSqr));
        for (var c : chairs) {
            Group g = GROUPS.get(c.getUUID());
            if (g != null && (!g.owner.equals(p.getUUID()) || g.chair != c)) continue;
            if (g == null) g = new Group(c, p.getUUID());
            for (int slot = 0; slot < SLOTS; slot++) {
                if (g.slots[slot] != null) continue;
                double a = Math.toRadians(c.getYRot() + slot * 90);
                Vec3 desired = c.position().add(Math.cos(a) * SLOT_RADIUS, 0, Math.sin(a) * SLOT_RADIUS);
                Vec3 goal = GroomingSession.findExit(m, desired);
                if (goal == null || goal.distanceToSqr(desired) > .7 || goal.distanceToSqr(c.position()) < 2.5 || !waitingSpace(m, goal))
                    continue;
                if (g.overlaps(goal)) continue;
                var path = m.getNavigation().createPath(BlockPos.containing(goal), 0);
                if (path == null || !path.canReach()) continue;
                Request r = new Request(m, g, slot, goal);
                GROUPS.put(c.getUUID(), g);
                g.slots[slot] = m.getUUID();
                REQUESTS.put(m.getUUID(), r);
                if (!InteractionAnimationGuard.acquire(m, InteractionAnimationGuard.Kind.GROOM_WAITING, r.token, null)) {
                    detach(r);
                    return false;
                }
                var state = REST.computeIfAbsent(m.getUUID(), id -> new RestState(m));
                state.phase = Phase.APPROACHING;
                GroomingSession.clear(m);
                if (!m.getNavigation().moveTo(path, 1.0)) {
                    cancel((ServerLevel) m.level(), m.getUUID());
                    return false;
                }
                return true;
            }
        }
        return false;
    }

    private static boolean waitingSpace(EntityMaid m, Vec3 pos) {
        if (!m.level().noCollision(m, GroomingSession.box(pos, GroomingSession.WIDTH, GroomingSession.HEIGHT)))
            return false;
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++) {
                var p = BlockPos.containing(pos.add(x * .55, -.1, z * .55));
                var b = m.level().getBlockState(p);
                if (b.getCollisionShape(m.level(), p).isEmpty() || !b.getFluidState().isEmpty() || b.is(Blocks.MAGMA_BLOCK) || b.is(Blocks.CACTUS)
                        || b.is(Blocks.CAMPFIRE) || b.is(Blocks.SOUL_CAMPFIRE) || b.is(Blocks.POWDER_SNOW))
                    return false;
            }
        return true;
    }

    /**
     * 所有女仆更新完后只由服务端确定一次赢家，平距按到达时间和UUID稳定排序。
     */
    @SubscribeEvent
    public static void select(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || GROUPS.isEmpty()) return;
        for (Group g : new ArrayList<>(GROUPS.values())) {
            var server = g.chair.getServer();
            if (server == null) continue;
            var p = server.getPlayerList().getPlayer(g.owner);
            if (p == null || p.getVehicle() != g.chair || GroomingSession.chairBusy(g.chair.getUUID()) || GroomingSession.playerBusy(g.owner))
                continue;
            var candidates = g.pending().stream().filter(r -> r.announced && !r.launching && base(p, r.maid) && GroomingSession.waiting(r.maid))
                    .sorted(Comparator.<Request>comparingDouble(r -> r.maid.distanceToSqr(p)).thenComparingLong(r -> r.arrived).thenComparing(r -> r.maid.getUUID())).toList();
            for (var r : candidates) {
                if (GroomingSession.startGroomingSession(p, r.maid, g.chair, GroomingSession.TriggerReason.AUTO_REQUEST)) {
                    r.launching = true;
                    break;
                }
                cancel(p.serverLevel(), r.maid.getUUID());
            }
        }
    }

    public static void onStarted(ServerPlayer p, EntityMaid chosen, EntityChair c) {
        Group group = GROUPS.get(c.getUUID());
        if (group == null || !group.owner.equals(p.getUUID())) return;
        Component selectedName = name(chosen);
        for (var r : group.pending()) {
            if (r.maid == chosen) {
                detach(r);
                REST.get(chosen.getUUID()).phase = Phase.GROOMING;
                continue;
            }
            boolean jealous = r.announced;
            finish(r.maid, Result.NOT_SELECTED);
            if (jealous && r.maid.isAlive())
                r.maid.getChatBubbleManager().addChatBubble(TextChatBubbleData.type2(Component.translatable(
                        "bubble.moreanimation.groom.jealous." + (r.maid.getRandom().nextInt(6) + 1), selectedName)));
        }
    }

    private static void detach(Request r) {
        REQUESTS.remove(r.maid.getUUID(), r);
        r.group.slots[r.slot] = null;
        if (Arrays.stream(r.group.slots).allMatch(Objects::isNull)) GROUPS.remove(r.group.chair.getUUID(), r.group);
    }

    public static void cancel(ServerLevel level, UUID id) {
        Request r = REQUESTS.get(id);
        if (r != null && r.maid.level() == level) finish(r.maid, Result.SAFETY_CANCELLED);
    }

    public static void groomingFinished(EntityMaid m) {
        var state = REST.get(m.getUUID());
        if (state != null && (state.phase == Phase.GROOMING || REQUESTS.containsKey(m.getUUID())))
            finish(m, Result.GROOMING_COMPLETED);
    }

    public static void finish(EntityMaid m, Result result) {
        Request r = REQUESTS.get(m.getUUID());
        if (r != null) {
            detach(r);
            if (r.launching) GroomingSession.cancelPreparing(m);
            else {
                GroomingSession.cancelWaiting(m);
                GroomingSession.clear(m);
                InteractionAnimationGuard.release(m.getUUID(), r.token);
            }
        }
        var state = REST.get(m.getUUID());
        if (state == null) return;
        long now = m.level().getGameTime();
        state.lastFinished = now;
        state.eligible = now + AutoGroomConfig.snapshot().intervalTicks();
        state.next = result == Result.CONFIG_DISABLED ? Long.MAX_VALUE : state.eligible;
        state.phase = Phase.COOLDOWN;
        LOG.info("[auto-groom-finish] maid={} result={} nextEligibleIn={}", m.getUUID(), result, state.eligible - now);
    }

    public static void attacked(EntityMaid m, Entity attacker) {
        if (!(m.level() instanceof ServerLevel level)) return;
        var r = REQUESTS.get(m.getUUID());
        if (r == null || r.launching) return;
        boolean feedback = GroomingSession.waiting(m) && attacker != null && attacker.getUUID().equals(m.getOwnerUUID());
        finish(m, feedback ? Result.OWNER_ATTACKED : Result.SAFETY_CANCELLED);
        if (feedback && m.isAlive()) {
            // 请求已移除，保护伤害事件与攻击意图事件都到达时也只反馈一次。
            MaidAnimationData.requestBody(m, "CLEANTAIL", MaidAnimationData.duration("CLEANTAIL"), MaidAnimationData.PRIORITY_INTERACTION, false);
            MaidAnimationData.temporaryExpression(m, "sosad");
            m.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.groom.rejected." + (m.getRandom().nextInt(6) + 1));
        }
    }

    static Component name(EntityMaid m) {
        Component model = m.isYsmModel() ? m.getYsmModelName() : ServerCustomPackLoader.SERVER_MAID_MODELS.getInfo(m.getModelId())
                .map(info -> ParseI18n.parse(info.getName())).orElse(Component.empty());
        if (readable(model)) return model;
        if (m.hasCustomName() && readable(m.getCustomName())) return m.getCustomName();
        Component display = m.getDisplayName();
        return readable(display) ? display : Component.translatable("entity.touhou_little_maid.maid");
    }

    private static boolean readable(Component n) {
        String text = n.getString();
        return !text.isBlank() && !text.contains("/") && !text.contains(":") && !text.startsWith("entity.") && !text.matches("[0-9a-fA-F-]{36}");
    }

    private static void removed(Entity e) {
        if (!(e.level() instanceof ServerLevel level)) return;
        if (e instanceof EntityMaid maid) {
            Request request = REQUESTS.get(maid.getUUID());
            if (request != null && request.maid == maid) cancel(level, maid.getUUID());
            var rest = REST.get(maid.getUUID());
            if (rest != null && rest.maid == maid) REST.remove(maid.getUUID(), rest);
        } else if (e instanceof EntityChair chair) {
            Group group = GROUPS.get(chair.getUUID());
            if (group != null && group.chair == chair) {
                for (var request : group.pending()) cancel(level, request.maid.getUUID());
            }
        } else if (e instanceof ServerPlayer player && !GROUPS.isEmpty()) {
            for (Group group : List.copyOf(GROUPS.values()))
                if (group.owner.equals(player.getUUID())) {
                    for (var request : group.pending()) cancel(level, request.maid.getUUID());
                }
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent e) {
        removed(e.getEntity());
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        removed(e.getEntity());
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent e) {
        for (var r : new ArrayList<>(REQUESTS.values())) cancel((ServerLevel) r.maid.level(), r.maid.getUUID());
        REST.clear();
        GROUPS.clear();
    }
}
