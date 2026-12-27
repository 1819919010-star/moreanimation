package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackPhysics;
import com.github.JumDa5he.moreanimation.sack.SackFootprint;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.scores.Team;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** 世界刻结束时统一结算同一只女仆的接触；原版推挤只提供中途位置，不改变物理行为。 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class CollisionContacts {
    private static final Logger LOG = LogManager.getLogger();
    private static final double MAX_STEP = 2, SAMPLE_MARGIN = 2 * MAX_STEP + ContactImpact.RELEASE_SLOP;
    private static final double DIAGNOSTIC_NEAR = .25, MIN_SUM = 1e-6;
    private static final int RELEASE_TICKS = 2, MAX_NEARBY_PAIRS = 32;
    // 小服直接比较在线玩家的真实碰撞箱，大服沿用区块空间索引，避免遍历全服。
    private static final int DIRECT_PLAYER_LIMIT = 16;
    private static final Map<EntityMaid, Samples> ACTIVE = new WeakHashMap<>();
    private static final Map<ServerLevel, ArrayList<EntityMaid>> READY = new WeakHashMap<>();

    private static final class Samples {
        final Map<UUID, Pair> pairs = new HashMap<>();
        final ContactImpact.Sweep sweep = new ContactImpact.Sweep();
        final ContactImpact.Sum sum = new ContactImpact.Sum();
        ManualHitPath manualPath;
        Vec3 position;
        AABB box;
        long tick = Long.MIN_VALUE, queued = Long.MIN_VALUE, seat;

        Pair nearby(Entity player, long now) {
            Pair pair = pairs.get(player.getUUID());
            if (pair == null && pairs.size() < MAX_NEARBY_PAIRS) {
                pair = new Pair();
                pairs.put(player.getUUID(), pair);
            }
            if (pair != null) pair.seen = now;
            return pair;
        }
    }

    private static final class Pair {
        Vec3 position, pushPlayer, pushMaid;
        AABB box, pushPlayerBox, pushMaidBox;
        long tick = Long.MIN_VALUE, seen, pushTick = Long.MIN_VALUE, seat;
        boolean touching, nearMiss, approachingSprint;
        Vec3 previousPlayerMotion, previousMaidMotion;
        int separated;
    }

    private CollisionContacts() {}

    /** 脚本改变支撑位置时，旧盒与新盒之间没有可归因于玩家的运动轨迹。 */
    public static void rebaseAfterPlacement(EntityMaid maid) {
        if (!maid.level().isClientSide()) ACTIVE.remove(maid);
    }

    @SubscribeEvent
    public static void teleport(EntityTeleportEvent event) {
        if (event.getEntity() instanceof EntityMaid maid && !maid.level().isClientSide()) {
            Samples samples = ACTIVE.get(maid);
            if (samples != null) samples.manualPath = null;
        }
    }

    static Vec3 manualOrigin(EntityMaid maid, Vec3 hint, long snapshot, int model) {
        Samples samples = ACTIVE.get(maid);
        Vec3 current = maid.position();
        return samples == null || samples.manualPath == null ? current
                : samples.manualPath.nearest(hint, current, maid.level().getGameTime(), snapshot, seat(maid), model);
    }

    /** 以直接座位及根载具识别换乘；上下车时吸附到座位的位移只作为新基线。 */
    private static long seat(Entity entity) {
        Entity vehicle = entity.getVehicle();
        return vehicle == null ? Long.MIN_VALUE : ((long) vehicle.getId() << 32) | Integer.toUnsignedLong(entity.getRootVehicle().getId());
    }

    /** 跟随原版与 TLM 生物渲染器的乘坐朝向，用当前逻辑刻作为插值终点。 */
    public static float bodyYaw(EntityMaid maid) {
        if (!(maid.getVehicle() instanceof LivingEntity mount) || !mount.shouldRiderSit()) return maid.yBodyRot;
        float head = maid.yHeadRot;
        float relative = Mth.clamp(Mth.wrapDegrees(head - mount.yBodyRot), -85f, 85f);
        return head - relative + (relative * relative > 2500f ? relative * .2f : 0f);
    }

    private static boolean eligible(EntityMaid maid) {
        return maid.isAlive() && !maid.isRemoved() && !maid.noPhysics
                && (maid.isSleeping() || maid.isPassenger() || maid.isVehicle() || maid.isPushable());
    }

    private static boolean eligible(EntityMaid maid, Entity player) {
        if (player == maid || !(player instanceof ServerPlayer) && !MaidSackState.of(maid).active()) return false;
        if (!player.isAlive() || player.isRemoved() || player.isSpectator() || player.noPhysics
                || maid.isPassengerOfSameVehicle(player) || !player.isPassenger() && !player.isPushable()) return false;
        // 与原版推挤选择器一致的队伍规则；单独处理可推性，允许观察不可推乘客自身的接触。
        Team a = maid.getTeam(), b = player.getTeam();
        Team.CollisionRule maidRule = a == null ? Team.CollisionRule.ALWAYS : a.getCollisionRule();
        Team.CollisionRule playerRule = b == null ? Team.CollisionRule.ALWAYS : b.getCollisionRule();
        if (maidRule == Team.CollisionRule.NEVER || playerRule == Team.CollisionRule.NEVER) return false;
        boolean allied = a != null && a.isAlliedTo(b);
        return allied ? maidRule != Team.CollisionRule.PUSH_OWN_TEAM && playerRule != Team.CollisionRule.PUSH_OWN_TEAM
                : maidRule != Team.CollisionRule.PUSH_OTHER_TEAMS && playerRule != Team.CollisionRule.PUSH_OTHER_TEAMS;
    }

    @SubscribeEvent
    public static void tick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof EntityMaid maid) || !(maid.level() instanceof ServerLevel level)) return;
        boolean sacked = MaidSackState.of(maid).active();
        if (!CollisionReactionConfig.ENABLED.get() || !eligible(maid) ||
                (sacked && !com.github.JumDa5he.moreanimation.sack.SackConfig.EXTERNAL_IMPACT.get())) {
            ACTIVE.remove(maid);
            return;
        }
        AABB box = contactBounds(maid);
        long now = level.getGameTime();
        Samples samples = ACTIVE.get(maid);
        var players = level.players();
        if (!sacked && players.size() <= DIRECT_PLAYER_LIMIT) {
            for (int i = 0; i < players.size(); i++) {
                ServerPlayer player = players.get(i);
                if (!withinSampleRange(box, player.getBoundingBox()) || !eligible(maid, player)) continue;
                if (samples == null) samples = start(maid);
                samples.nearby(player, now);
            }
        } else {
            // 麻袋允许非玩家实体撞击，保持全实体查询和原有的队伍、乘坐过滤。
            AABB search = box.inflate(SAMPLE_MARGIN);
            java.util.List<? extends Entity> nearby = sacked
                    ? level.getEntities(maid, search, source -> eligible(maid, source))
                    : level.getEntitiesOfClass(ServerPlayer.class, search, player -> eligible(maid, player));
            for (Entity source : nearby) {
                if (samples == null) samples = start(maid);
                samples.nearby(source, now);
            }
        }
        // 刚离开范围的对象仍需在世界刻末结算最后一段运动。
        if (samples == null) return;
        if (samples.queued != now) {
            samples.queued = now;
            READY.computeIfAbsent(level, ignored -> new ArrayList<>()).add(maid);
        }
    }

    private static Samples start(EntityMaid maid) {
        var samples = new Samples();
        ACTIVE.put(maid, samples);
        return samples;
    }

    static boolean withinSampleRange(AABB box, AABB player) {
        return player.intersects(box.minX - SAMPLE_MARGIN, box.minY - SAMPLE_MARGIN, box.minZ - SAMPLE_MARGIN,
                box.maxX + SAMPLE_MARGIN, box.maxY + SAMPLE_MARGIN, box.maxZ + SAMPLE_MARGIN);
    }

    /** 在原版检测到盒相交、写入推力之前记录，两边都调用时只保留本刻第一次。 */
    public static void witness(EntityMaid maid, Entity player) {
        if (!(maid.level() instanceof ServerLevel level) || !CollisionReactionConfig.ENABLED.get()) return;
        Samples samples = ACTIVE.get(maid);
        if (samples == null) return;
        Pair pair = samples.pairs.get(player.getUUID());
        long now = level.getGameTime();
        if (pair == null || pair.touching || pair.pushTick == now || !eligible(maid) || !eligible(maid, player)) return;
        AABB p = player.getBoundingBox(), m = contactBounds(maid);
        if (!p.intersects(m)) return;
        pair.pushTick = pair.seen = now;
        pair.pushPlayerBox = p;
        pair.pushMaidBox = m;
        pair.pushPlayer = player.position();
        pair.pushMaid = maid.position();
    }

    @SubscribeEvent
    public static void finish(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        var ready = READY.get(level);
        if (ready == null || ready.isEmpty()) return;
        for (EntityMaid maid : ready) {
            Samples samples = ACTIVE.get(maid);
            if (samples == null || maid.level() != level) continue;
            if (!CollisionReactionConfig.ENABLED.get() || !eligible(maid)) ACTIVE.remove(maid);
            else settle(level, maid, samples);
        }
        ready.clear();
    }

    private static void settle(ServerLevel level, EntityMaid maid, Samples s) {
        long now = level.getGameTime();
        AABB box = contactBounds(maid);
        Vec3 pos = maid.position();
        long maidSeat = seat(maid);
        if (CollisionReactionConfig.ACTIVE_ENABLED.get()) {
            if (s.manualPath == null) s.manualPath = new ManualHitPath();
            s.manualPath.record(now, pos, maidSeat, ActivePushPullTarget.modelStamp(maid));
        } else s.manualPath = null;
        boolean continuous = s.box != null && now - s.tick == 1 && s.seat == maidSeat
                && pos.distanceToSqr(s.position) <= MAX_STEP * MAX_STEP;
        boolean debug = CollisionReactionConfig.DEBUG.get();
        s.sum.clear();
        boolean lying = SackPhysics.of(maid).phase() == SackPhysics.Phase.LYING;
        Vec3 maidMotion = continuous ? motion(pos, s.position) : null;
        var entries = s.pairs.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            Pair p = entry.getValue();
            Entity player = level.getEntity(entry.getKey());
            if (player == null || !eligible(maid, player)) {
                entries.remove();
                continue;
            }
            AABB pBox = player.getBoundingBox();
            Vec3 pPos = player.position();
            long playerSeat = seat(player);
            boolean prior = continuous && p.box != null && now - p.tick == 1 && p.seat == playerSeat
                    && pPos.distanceToSqr(p.position) <= MAX_STEP * MAX_STEP;
            boolean overlap = ContactImpact.touching(pBox, box, ContactImpact.CONTACT_SLOP)
                    && (!lying || SackFootprint.touches(maid,pBox,pBox,now));
            if (!prior) {
                p.touching = overlap;
                p.separated = 0;
                p.nearMiss = false;
                if (debug && overlap) {
                    LOG.info("碰撞基线 女仆={} 玩家={} 刻={} 已重叠，缺前一刻连续运动样本", maid.getId(), player.getId(), now);
                    CollisionContactDebugPacket.send(player, maid, "基线已重叠，等待分离后重新接触", null, null, null);
                }
            } else if (p.touching) {
                if (ContactImpact.touching(pBox, box, ContactImpact.RELEASE_SLOP)
                        && (!lying || SackFootprint.touches(maid,pBox,pBox.inflate(ContactImpact.RELEASE_SLOP),now))) p.separated = 0;
                else if (++p.separated >= RELEASE_TICKS) {
                    p.touching = false;
                    p.separated = 0;
                    if (debug) {
                        LOG.info("碰撞分离 女仆={} 玩家={} 刻={}", maid.getId(), player.getId(), now);
                        CollisionContactDebugPacket.send(player, maid, "已分离，已允许下次接触",
                                pPos.subtract(p.position), pos.subtract(s.position), null);
                    }
                }
            } else if (debug || lying || overlap || p.pushTick == now || !pBox.equals(p.box) || !box.equals(s.box)) {
                enter(maid, player, now, s, p, box, pos, pBox, pPos, overlap, debug);
            }
            p.previousPlayerMotion = prior ? motion(pPos, p.position) : null;
            p.previousMaidMotion = prior ? maidMotion : null;
            p.approachingSprint = player instanceof ServerPlayer runner && runner.isSprinting();
            p.position = pPos;
            p.box = pBox;
            p.tick = now;
            p.seat = playerSeat;
            // 刚离开候选范围仍结算最后一段轨迹，随后立即释放。
            if (p.seen != now) entries.remove();
        }
        s.box = box;
        s.position = pos;
        s.tick = now;
        s.seat = maidSeat;
        if (s.sum.count() > 0) publish(maid, s.sum, now, debug);
        if (s.pairs.isEmpty()) ACTIVE.remove(maid);
    }

    private static Vec3 motion(Vec3 current, Vec3 previous) {
        return current.x == previous.x && current.y == previous.y && current.z == previous.z
                ? Vec3.ZERO : current.subtract(previous);
    }

    private static AABB contactBounds(EntityMaid maid) {
        return SackPhysics.of(maid).phase() == SackPhysics.Phase.LYING
                ? SackFootprint.bounds(maid, maid.level().getGameTime()) : maid.getBoundingBox();
    }

    private static void enter(EntityMaid maid, Entity player, long now, Samples s, Pair p,
                              AABB box, Vec3 pos, AABB pBox, Vec3 pPos, boolean overlap, boolean debug) {
        boolean witness = p.pushTick == now && p.pushPlayer.distanceToSqr(p.position) <= MAX_STEP * MAX_STEP
                && p.pushMaid.distanceToSqr(s.position) <= MAX_STEP * MAX_STEP;
        AABB pm = witness ? p.pushMaidBox : box, pp = witness ? p.pushPlayerBox : pBox;
        double t = s.sweep.first(p.box, pp, s.box, pm);
        if (!witness && !overlap && !Double.isFinite(t)) {
            if (debug) {
                boolean near = pBox.inflate(DIAGNOSTIC_NEAR).intersects(box);
                if (near && !p.nearMiss) {
                    LOG.info("碰撞近失 女仆={} 玩家={} 刻={} 接近但当前盒/推挤/扫掠均未接触", maid.getId(), player.getId(), now);
                    CollisionContactDebugPacket.send(player, maid, "已接近，盒与扫掠均未命中",
                            pPos.subtract(p.position), pos.subtract(s.position), null);
                }
                p.nearMiss = near;
            }
            return;
        }
        if (SackPhysics.of(maid).phase() == SackPhysics.Phase.LYING &&
                !SackFootprint.touches(maid, p.box, pp, now)) return;
        p.touching = true;
        p.nearMiss = false;
        p.separated = 0;
        if (SustainedForceSessions.controlsPair(maid, player)) return;
        // 在首次进入的一侧求法线，穿过中心后也不会错误地向来路倾斜。
        if (!Double.isFinite(t)) t = 1;
        AABB contactMaid = ContactImpact.at(s.box, pm, t), contactPlayer = ContactImpact.at(p.box, pp, t);
        Vec3 vm = pos.subtract(s.position), vp = pPos.subtract(p.position);
        double min = CollisionReactionConfig.MIN_SPEED.get(), full = CollisionReactionConfig.FULL_SPEED.get();
        float yaw = bodyYaw(maid);
        ContactImpact hit = ContactImpact.calculate(contactPlayer, contactMaid, vp, vm, yaw, min, full);
        // 若原版推挤后已退开，整刻净位移会低估接近速度。仅使用真实推挤见证前的位移作为保守补充。
        if (witness) {
            Vec3 wm = p.pushMaid.subtract(s.position), wp = p.pushPlayer.subtract(p.position);
            ContactImpact beforePush = ContactImpact.calculate(contactPlayer, contactMaid, wp, wm, yaw, min, full);
            if (beforePush != null && (hit == null || beforePush.closingSpeed() > hit.closingSpeed())) {
                hit = beforePush;
                vm = wm;
                vp = wp;
            }
        }
        // 推挤回调可能处在其中一方行走前，使用最近一个完整的同向入射样本，避免取到被推开的末速度。
        if (witness && p.previousPlayerMotion != null && player instanceof ServerPlayer && !MaidSackState.of(maid).active()) {
            var prior = ContactImpact.calculate(contactPlayer,contactMaid,p.previousPlayerMotion,p.previousMaidMotion,yaw,min,full);
            if (prior != null && (hit == null || prior.closingSpeed() > hit.closingSpeed()) &&
                    p.previousPlayerMotion.subtract(p.previousMaidMotion).dot(pPos.subtract(p.position).subtract(pos.subtract(s.position))) >= 0) {
                hit = prior;
                vp = p.previousPlayerMotion;
                vm = p.previousMaidMotion;
            }
        }
        if (debug) {
            String result = hit == null ? "方向无解" : hit.strength() == 0 ? "未过速度阈值" : "参与同刻合力";
            String guard = CollisionReactionGuard.blockReason(maid);
            String phase = (witness ? "原版推挤" : overlap ? "当前盒接触" : "扫掠接触")
                    + " / " + (guard != null && hit != null && hit.strength() > 0 ? guard : result);
            CollisionContactDebugPacket.send(player, maid, phase, vp, vm, hit);
            LOG.info("碰撞进入 女仆={} 玩家={} 刻={} 新接触=true 当前重叠={} 原版推挤={} 扫掠入时={} 玩家盒={} 女仆盒={} 玩家位移={} 女仆位移={} 相对位移={} 法线/世界力/局部右前/接近速度/强度={} 阈值={} 结果={}",
                    maid.getId(), player.getId(), now, overlap, witness, t, contactPlayer, contactMaid,
                    vp, vm, vp.subtract(vm), hit, min, result);
        }
        if (hit == null || hit.strength() <= 0) return;
        var grade = CollisionImpactPacket.Grade.LIGHT;
        if (player instanceof ServerPlayer owner && !MaidSackState.of(maid).active()) {
            // 擦过时相对切向速度再大也只给轻档。
            double alignment = hit.closingSpeed() / Math.max(1.e-6, vp.subtract(vm).horizontalDistance());
            grade = CollisionGrade.select(hit.closingSpeed(), alignment, full, owner.isSprinting() || p.approachingSprint);
            hit = hit.rescale(CollisionGrade.strength(grade, hit.strength(), hit.closingSpeed(), min, full, alignment));
        }
        s.sum.add(hit, grade);
    }

    private static void publish(EntityMaid maid, ContactImpact.Sum sum, long now, boolean debug) {
        double length = sum.length();
        String reason = CollisionReactionGuard.blockReason(maid);
        if (length <= MIN_SUM || reason != null) {
            if (debug) LOG.info("碰撞合力拒绝 女仆={} 刻={} 人数={} 合力={} 原因={}",
                    maid.getId(), now, sum.count(), length, reason != null ? reason : "合力抵消或过小");
            return;
        }
        float right = sum.right(length), forward = sum.forward(length), strength = (float) Math.min(1, length);
        var grade = sum.grade(length);
        float yaw = bodyYaw(maid);
        float stride = grade == CollisionImpactPacket.Grade.SPRINT ? SprintStagger.start(maid, right, forward, yaw) : 0;
        long sequence = CollisionImpactPacket.send(maid,right,forward,strength,sum.torqueRight(),sum.torqueUp(),sum.torqueForward(),
                yaw,null,grade,stride > 0 ? maid.position() : null,stride);
        if (debug) LOG.info("碰撞合力已发 女仆={} 刻={} 事件号={} 人数={} 局部右前=({},{}) 强度={}",
                maid.getId(), now, sequence, sum.count(), right, forward, strength);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof EntityMaid maid) ACTIVE.remove(maid);
        else if (event.getEntity() instanceof ServerPlayer player)
            ACTIVE.values().forEach(samples -> samples.pairs.remove(player.getUUID()));
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            READY.remove(level);
            ACTIVE.keySet().removeIf(maid -> maid.level() == level);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) { ACTIVE.clear(); READY.clear(); }
}
