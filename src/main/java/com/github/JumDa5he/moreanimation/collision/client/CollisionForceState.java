package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.*;
import com.github.tartaricacid.touhoulittlemaid.block.BlockMaidBed;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.apache.logging.log4j.LogManager;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 每只实际收到冲量的女仆共用一份模拟，渲染通道只读取相邻逻辑刻的插值。
 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class CollisionForceState {
    public record Pose(float right, float forward, float headRight, float headForward, CollisionArmBalance.Frame arms,
                       float offsetRight, float offsetForward, float twist, float headTwist, float hipRight,
                       float hipForward) {
        public Pose(float right, float forward, float headRight, float headForward, CollisionArmBalance.Frame arms,
                    float offsetRight, float offsetForward, float twist) {
            this(right, forward, headRight, headForward, arms, offsetRight, offsetForward, twist, 0, 0, 0);
        }

        public Pose(float right, float forward, float headRight, float headForward, CollisionArmBalance.Frame arms, float offsetRight, float offsetForward) {
            this(right, forward, headRight, headForward, arms, offsetRight, offsetForward, 0);
        }

        private static final Pose ZERO = new Pose(0, 0, 0, 0, CollisionArmBalance.Frame.REST, 0, 0, 0);

        private Pose interpolate(Pose next, float t) {
            return new Pose(Mth.lerp(t, right, next.right), Mth.lerp(t, forward, next.forward),
                    Mth.lerp(t, headRight, next.headRight), Mth.lerp(t, headForward, next.headForward),
                    arms.mix(next.arms, t), Mth.lerp(t, offsetRight, next.offsetRight), Mth.lerp(t, offsetForward, next.offsetForward),
                    Mth.lerp(t, twist, next.twist), Mth.lerp(t, headTwist, next.headTwist),
                    Mth.lerp(t, hipRight, next.hipRight), Mth.lerp(t, hipForward, next.hipForward));
        }
    }

    private static final Map<UUID, CollisionForceState> ACTIVE = new HashMap<>();
    // 短反应回稳后仍记住序号，重复投递不能凭同一个事件重建弹簧。
    private static final Map<EntityMaid, Long> LAST_MANUAL = new WeakHashMap<>();
    private static final int MAX_AGE = 40, MAX_LEAD = 20;
    // 同一刻可同时收到实体碰撞和多个独立按键，队列仍有硬上限。
    private static final int MAX_PENDING = 4 * (MAX_AGE + MAX_LEAD + 1);
    private final ArrayDeque<CollisionImpactPacket> pending = new ArrayDeque<>();
    private final CollisionSpring.Timeline roll, pitch, headRoll, headPitch;
    private CollisionSpring.Timeline twist, headTwist, pelvisRight, pelvisForward;
    private HeadPhysicsState neck;
    private final int entityId;
    private long tick, sequence, lastEventTick = Long.MIN_VALUE;
    private ClientCollisionTrace trace;
    private int constraintMask = -1;
    private long constraintTick = Long.MIN_VALUE;
    private double rollLimit, pitchLimit, offsetLimit;
    private ImpactResponseProfile profile;
    private float simulationYaw;
    private double basisCos = 1, basisSin;
    private double seatClearance = 1, previousSeatClearance = 1;
    private final CollisionArmBalance armBalance;
    private SprintBalance sprintBalance;
    private final CollisionTailDynamics tails = new CollisionTailDynamics();
    final CollisionLegMotion legs = new CollisionLegMotion();
    LimbImpactState limbs;
    SustainedForcePose hold;
    private double lastRight, lastForward, shownRight, shownForward;
    private Pose previous = Pose.ZERO, current = Pose.ZERO;
    private static final double HEAD_FREQUENCY_FACTOR = .78;

    private CollisionForceState(EntityMaid maid, long now, long firstEvent, float impactYaw) {
        profile = ImpactResponseProfile.select(maid);
        simulationYaw = simulationBasis(maid, Float.isFinite(impactYaw) ? impactYaw : CollisionContacts.bodyYaw(maid));
        entityId = maid.getId();
        tick = Math.min(now, firstEvent) - 1;
        double omega = profile.omega();
        double ratio = profile.damping();
        double maxHead = Math.toRadians(CollisionReactionConfig.HEAD.get());
        long start = Math.min(firstEvent, now);
        configureLimits();
        armBalance = new CollisionArmBalance(start, Math.toRadians(CollisionReactionConfig.ARM_SPREAD.get()));
        roll = new CollisionSpring.Timeline(start, rollLimit, omega, ratio);
        pitch = new CollisionSpring.Timeline(start, pitchLimit, omega, ratio);
        headRoll = new CollisionSpring.Timeline(start, maxHead, omega * HEAD_FREQUENCY_FACTOR, ratio);
        headPitch = new CollisionSpring.Timeline(start, maxHead, omega * HEAD_FREQUENCY_FACTOR, ratio);
    }

    /**
     * 睡姿的两个弹簧从发力第一刻就沿床的宽、长轴求解；绘制端再核验床的两半与支撑面。
     */
    private static float simulationBasis(EntityMaid maid, float fallback) {
        if (!maid.isSleeping()) return fallback;
        var pos = maid.getSleepingPos().orElse(null);
        if (pos == null || !maid.level().isLoaded(pos)) return fallback;
        var state = maid.level().getBlockState(pos);
        if (state.getBlock() instanceof BlockMaidBed) return state.getValue(BlockMaidBed.FACING).toYRot();
        if (state.getBlock() instanceof BedBlock) return state.getValue(BedBlock.FACING).toYRot();
        return fallback;
    }

    private void configureLimits() {
        rollLimit = Math.toRadians(Math.min(CollisionReactionConfig.ROLL.get(), profile.maxRollAngle));
        pitchLimit = Math.toRadians(Math.min(CollisionReactionConfig.PITCH.get(), profile.maxPitchAngle));
        offsetLimit = CollisionReactionConfig.TORSO_OFFSET.get() * profile.torsoOffsetGain;
    }

    private void changeProfile(ImpactResponseProfile next, long boundary) {
        if (profile == next) return;
        profile = next;
        configureLimits();
        double omega = next.omega(), damping = next.damping();
        double maxHead = Math.toRadians(CollisionReactionConfig.HEAD.get());
        roll.configureAt(boundary, rollLimit, omega, damping);
        pitch.configureAt(boundary, pitchLimit, omega, damping);
        if (twist != null) twist.configureAt(boundary, twistLimit(), omega, damping);
        if (headTwist != null) headTwist.configureAt(boundary, maxHead, omega * HEAD_FREQUENCY_FACTOR, damping);
        if (pelvisRight != null) {
            pelvisRight.configureAt(boundary, offsetLimit, omega, damping);
            pelvisForward.configureAt(boundary, offsetLimit, omega, damping);
        }
        headRoll.configureAt(boundary, maxHead, omega * HEAD_FREQUENCY_FACTOR, damping);
        headPitch.configureAt(boundary, maxHead, omega * HEAD_FREQUENCY_FACTOR, damping);
    }

    public static void receive(CollisionImpactPacket packet) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(packet.dimension())
                || !(level.getEntity(packet.entityId()) instanceof EntityMaid maid) || !maid.getUUID().equals(packet.uuid())
                || !CollisionReactionConfig.ENABLED.get()) return;
        String rejected = CollisionReactionGuard.blockReason(maid);
        if (rejected != null) {
            if (CollisionReactionConfig.DEBUG.get()) LogManager.getLogger("MoreAnimation/Collision").info(
                    "冲击 {} 客户端拒绝 女仆={} 原因={}", packet.sequence(), maid.getUUID(), rejected);
            return;
        }
        long now = level.getGameTime(), age = now - packet.tick();
        if (!Float.isFinite(packet.torqueRight()) || !Float.isFinite(packet.torqueUp()) || !Float.isFinite(packet.torqueForward())
                || Math.abs(packet.torqueRight()) > 1.001 || Math.abs(packet.torqueUp()) > 1.001 || Math.abs(packet.torqueForward()) > 1.001)
            return;
        if (age > MAX_AGE || age < -MAX_LEAD || !Float.isFinite(packet.strength()) || packet.strength() <= 0 || packet.strength() > 1
                || !Float.isFinite(packet.right()) || !Float.isFinite(packet.forward())
                || Math.hypot(packet.right(), packet.forward()) > 1.001) return;
        if (packet.manual() != null) {
            float up = packet.manual().up();
            if (!Float.isFinite(up) || up * up + packet.right() * packet.right() + packet.forward() * packet.forward() > 1.002
                    || maid.isSleeping() || packet.sequence() <= LAST_MANUAL.getOrDefault(maid, 0L)) return;
        }
        CollisionForceState s = ACTIVE.get(maid.getUUID());
        if (s == null || s.entityId != maid.getId() || now < s.tick || now - s.tick > MAX_AGE) {
            s = new CollisionForceState(maid, now, packet.tick(), packet.basisYaw());
            ACTIVE.put(maid.getUUID(), s);
        }
        if (packet.sequence() <= s.sequence || packet.tick() < s.lastEventTick || s.pending.size() >= MAX_PENDING)
            return;
        s.sequence = packet.sequence();
        s.lastEventTick = packet.tick();
        s.pending.addLast(packet);
        if (packet.manual() != null) {
            LAST_MANUAL.put(maid, packet.sequence());
            BoneHitDebug.accept(packet);
        }
    }

    static void acceptHold(EntityMaid maid, ForceSessionFrame frame) {
        long now = maid.level().getGameTime();
        var s = ACTIVE.get(maid.getUUID());
        if (frame.ended()) {
            if (s != null && s.hold != null) s.hold.update(frame, now);
            return;
        }
        if (CollisionReactionGuard.blocked(maid) || !ActivePushPullTarget.matchesStamp(maid, frame.modelStamp())) return;
        if (s == null || s.entityId != maid.getId() || now < s.tick || now - s.tick > MAX_AGE) {
            s = new CollisionForceState(maid, now, now, CollisionContacts.bodyYaw(maid));
            ACTIVE.put(maid.getUUID(), s);
        }
        if (s.hold == null || !s.hold.frame.sessionId().equals(frame.sessionId())) {
            if (s.hold != null && s.hold.frame.startTick() > frame.startTick()) return;
            s.hold = new SustainedForcePose(frame, now);
        } else s.hold.update(frame, now);
    }

    private void sustain(EntityMaid maid, long now, float bodyYaw) {
        if (limbs != null) limbs.hold = null;
        if (hold == null) return;
        if (!hold.advance(maid, now, bodyYaw)) {
            hold = null;
            return;
        }
        var f = hold.frame;
        var distribution = LocalImpactResolver.forRegion(f.region());
        if (!maid.isSleeping() && (distribution.chain() != null && hold.weight() > 0 || hold.suspendedPose())) {
            if (limbs == null) limbs = new LimbImpactState();
            limbs.sustain(hold);
        }
        boolean seated = profile == ImpactResponseProfile.SITTING || profile == ImpactResponseProfile.SACK_SITTING;
        var grip = hold.articulation;
        grip.advance(f, now, bodyYaw, seated, maid.isSleeping(), !hold.drives());
        if (!hold.drives()) return;
        double bodyShare = f.traction().transfer();
        if (f.region().appendage()) tails.external.drive(f);
        var force = f.force();
        var moment = f.torque();
        double basis = Math.toRadians(simulationYaw), c = Math.cos(basis), s = Math.sin(basis);
        double x = -force.x * c - force.z * s, z = -force.x * s + force.z * c;
        // 关节目标在身体坐标里求解，再换到模拟坐标。面对玩家时，力变小不会抹去头颈已经保持的侧倾。
        double transfer = Math.min(1, f.rootVelocity().horizontalDistance() * 14);
        boolean shell = f.boneId() == com.github.JumDa5he.moreanimation.sack.SackFootprint.SHELL_HIT;
        double rx = grip.chestSide * basisCos + grip.chestForward * basisSin;
        double rz = grip.chestForward * basisCos - grip.chestSide * basisSin;
        // 袋壳的承力沿用 SackPhysics 及原有倾倒参数。
        if (shell) {
            double load = distribution.torso() + transfer * (1 - distribution.torso()) * .42;
            rx = (x + 1.5 * (-moment.x * s + moment.z * c)) * load * profile.rollGain;
            rz = (z - 1.5 * (-moment.x * c - moment.z * s)) * load * profile.pitchGain;
        }
        roll.driveAt(now, rx);
        pitch.driveAt(now, rz);
        if (pelvisRight == null) {
            pelvisRight = new CollisionSpring.Timeline(now, offsetLimit, profile.omega(), profile.damping());
            pelvisForward = new CollisionSpring.Timeline(now, offsetLimit, profile.omega(), profile.damping());
        }
        pelvisRight.driveAt(now, x * (distribution.pelvis() + .22 * transfer) * bodyShare);
        pelvisForward.driveAt(now, z * (distribution.pelvis() + .22 * transfer) * bodyShare);
        if (twist == null) twist = new CollisionSpring.Timeline(now, twistLimit(), profile.omega(), profile.damping());
        twist.driveAt(now, shell ? 3 * moment.y * distribution.torso() : grip.chestTwist);
        if (f.region() == HitRegion.HEAD) {
            if (maid.isSleeping()) {
                // 睡姿只把头颈目标投到床面偏移，上身不会沿站姿的髋轴旋转。
                headRoll.driveAt(now, (grip.headRoll * basisCos + grip.headPitch * basisSin) / 35.);
                headPitch.driveAt(now, (grip.headPitch * basisCos - grip.headRoll * basisSin) / 35.);
            } else {
                if (neck == null) neck = new HeadPhysicsState(now);
                neck.driveGrip(now, grip);
            }
        } else {
            headRoll.driveAt(now, x * distribution.head() * bodyShare);
            headPitch.driveAt(now, z * distribution.head() * bodyShare);
        }
        double angle = Math.toRadians(bodyYaw), cs = Math.cos(angle), sn = Math.sin(angle);
        double right = -force.x * cs - force.z * sn, forward = -force.x * sn + force.z * cs;
        tails.sustainedDirection(right, forward);
        if (CollisionReactionConfig.ARMS.get()) armBalance.drive(now, right, forward,
                profile.armReactionGain * (distribution.armBalance() + .17 * transfer) * bodyShare);
        if (Double.isFinite(profile.stepThreshold) && CollisionLegMotion.standing(maid)
                && f.grounded() && !f.traction().carrying() && bodyShare > .05)
            legs.sustainMotion(maid, now, right, forward, f.rootVelocity(), f.displacement(), f.sessionId());
    }

    private Pose pose(double right, double forward, double headRight, double headForward, boolean prior) {
        double x = rollLimit > 0 ? right / rollLimit : 0;
        double z = pitchLimit > 0 ? forward / pitchLimit : 0;
        if (profile == ImpactResponseProfile.SLEEPING || profile == ImpactResponseProfile.SPECIAL_SLEEPING) {
            double lateral = rollLimit > 0 ? (right * basisCos + forward * basisSin) / rollLimit : 0;
            double along = pitchLimit > 0 ? (forward * basisCos - right * basisSin) / pitchLimit : 0;
            x = lateral * basisCos - along * basisSin;
            z = lateral * basisSin + along * basisCos;
        }
        double magnitude = Math.hypot(x, z), scale = offsetLimit / Math.max(1, magnitude);
        double clearance = prior ? previousSeatClearance : seatClearance;
        double hipX = sample(pelvisRight, prior), hipZ = sample(pelvisForward, prior);
        double hipMagnitude = Math.hypot(hipX, hipZ);
        double hipScale = hipMagnitude > offsetLimit ? clearance * offsetLimit / hipMagnitude : clearance;
        double headYaw = sample(headTwist, prior);
        double headScale = clearance;
        if (headTwist != null) {
            double length = Math.sqrt(headRight * headRight + headForward * headForward + headYaw * headYaw);
            double limit = Math.toRadians(CollisionReactionConfig.HEAD.get());
            if (length > limit) headScale *= limit / length;
        }
        return new Pose((float) right, (float) forward,
                (float) ((headRight * basisCos - headForward * basisSin) * headScale),
                (float) ((headRight * basisSin + headForward * basisCos) * headScale),
                CollisionReactionConfig.ARMS.get() ? armBalance.frame(prior) : CollisionArmBalance.Frame.REST,
                (float) (x * scale), (float) (z * scale),
                (float) (sample(twist, prior) * clearance), (float) (headYaw * headScale),
                (float) ((hipX * basisCos - hipZ * basisSin) * hipScale), (float) ((hipX * basisSin + hipZ * basisCos) * hipScale));
    }

    private static double sample(CollisionSpring.Timeline spring, boolean prior) {
        return spring == null ? 0 : prior ? spring.previous() : spring.current();
    }

    private double twistLimit() {
        return Math.min(rollLimit, pitchLimit) * .65;
    }

    private void receiveThrough(long frame, float bodyYaw) {
        while (!pending.isEmpty() && pending.peekFirst().tick() <= frame) {
            var packet = pending.removeFirst();
            var hit = packet.inBasis(bodyYaw);
            if (hit.grade() == CollisionImpactPacket.Grade.SPRINT && (profile == ImpactResponseProfile.STANDING || profile == ImpactResponseProfile.WALKING))
                sprintBalance = new SprintBalance(packet);
            var force = packet.inBasis(simulationYaw, bodyYaw);
            double x = force.right() * force.strength(), z = force.forward() * force.strength();
            var distribution = force.manual() == null ? null : LocalImpactResolver.forRegion(force.manual().region());
            double transfer = distribution == null ? 1 : force.manual().region().transmission(force.manual().zone());
            if (distribution != null && force.manual().region().appendage()) tails.external.impulse(packet);
            if (distribution != null) {
                if (distribution.chain() != null) {
                    if (limbs == null) limbs = new LimbImpactState();
                    limbs.impact(packet);
                }
                // 力矩分量随交点高度和左右偏移改变，每条弹簧只收到该部位分配的份额。
                if (pelvisRight == null) {
                    pelvisRight = new CollisionSpring.Timeline(hit.tick(), offsetLimit, profile.omega(), profile.damping());
                    pelvisForward = new CollisionSpring.Timeline(hit.tick(), offsetLimit, profile.omega(), profile.damping());
                }
                pelvisRight.impulseAt(hit.tick(), x * distribution.pelvis() * transfer);
                pelvisForward.impulseAt(hit.tick(), z * distribution.pelvis() * transfer);
                x += .40 * force.torqueForward();
                z -= .40 * force.torqueRight();
                if (force.torqueUp() != 0) {
                    if (twist == null)
                        twist = new CollisionSpring.Timeline(hit.tick(), twistLimit(), profile.omega(), profile.damping());
                    twist.impulseAt(hit.tick(), force.torqueUp() * distribution.torso() * transfer);
                    if (force.manual().region() != HitRegion.HEAD) {
                        if (headTwist == null) headTwist = new CollisionSpring.Timeline(hit.tick(),
                                Math.toRadians(CollisionReactionConfig.HEAD.get()), profile.omega() * HEAD_FREQUENCY_FACTOR, profile.damping());
                        headTwist.impulseAt(hit.tick(), force.torqueUp() * distribution.head() * transfer);
                    }
                }
            }
            double body = distribution == null ? 1 : distribution.torso() * transfer * 1.42;
            double head = distribution == null ? -profile.headLagGain : distribution.head() * transfer * 1.24;
            double arm = profile.armReactionGain * (distribution == null ? 1 : distribution.armBalance() * transfer);
            if (CollisionReactionConfig.ARMS.get()) armBalance.impact(hit.tick(), hit.right(), hit.forward(),
                    hit.strength() * arm, hit.torqueRight() * arm, hit.torqueUp() * arm, hit.torqueForward() * arm);
            tails.impact(hit.sequence(), hit.right(), hit.forward());
            legs.impact(hit, profile.stepThreshold, distribution == null ? 1 : distribution.support() * transfer);
            roll.impulseAt(hit.tick(), x * profile.rollGain * body);
            pitch.impulseAt(hit.tick(), z * profile.pitchGain * body);
            if (distribution != null && force.manual().region() == HitRegion.HEAD) {
                if (neck == null) neck = new HeadPhysicsState(hit.tick());
                neck.impulse(force, head);
            } else {
                headRoll.impulseAt(hit.tick(), x * head);
                headPitch.impulseAt(hit.tick(), z * head);
            }
            if (CollisionReactionConfig.DEBUG.get()) {
                if (trace != null) trace.finish("下一次冲量");
                trace = new ClientCollisionTrace(hit, roll.impulseVelocity(), pitch.impulseVelocity());
            }
        }
    }

    private void advanceTo(EntityMaid maid, long now) {
        if (now == tick && (pending.isEmpty() || pending.peekFirst().tick() > now)) return;
        // 共用同一游戏时钟。补过的刻逐刻推进，收包不依赖屏幕刷新的频率。
        float yaw = CollisionContacts.bodyYaw(maid);
        boolean previouslyOnBed = profile == ImpactResponseProfile.SLEEPING || profile == ImpactResponseProfile.SPECIAL_SLEEPING;
        float nextBasis = simulationBasis(maid, previouslyOnBed && !maid.isSleeping() ? yaw : simulationYaw);
        changeProfile(ImpactResponseProfile.select(maid), tick);
        if (nextBasis != simulationYaw) {
            double turn = Math.toRadians(nextBasis - simulationYaw);
            double c = Math.cos(turn), s = Math.sin(turn);
            roll.rotateBasis(pitch, tick, c, s);
            headRoll.rotateBasis(headPitch, tick, c, s);
            if (pelvisRight != null) pelvisRight.rotateBasis(pelvisForward, tick, c, s);
            if (neck != null) neck.changeBasis(tick, c, s);
            simulationYaw = nextBasis;
        }
        double delta = Math.toRadians(yaw - simulationYaw);
        basisCos = Math.cos(delta);
        basisSin = Math.sin(delta);
        do {
            long frame = Math.min(tick + 1, now);
            receiveThrough(frame, yaw);
            if (frame > tick) sustain(maid, frame, yaw);
            armBalance.advance(frame);
            if (limbs != null) {
                limbs.advance(frame);
                if (limbs.resting()) limbs = null;
            }
            roll.sampleThrough(frame);
            pitch.sampleThrough(frame);
            if (twist != null) twist.sampleThrough(frame);
            if (headTwist != null) headTwist.sampleThrough(frame);
            if (neck != null) neck.advance(frame);
            if (pelvisRight != null) {
                pelvisRight.sampleThrough(frame);
                pelvisForward.sampleThrough(frame);
            }
            headRoll.sampleThrough(frame);
            headPitch.sampleThrough(frame);
            if (frame > tick) {
                double r = roll.current() * basisCos - pitch.current() * basisSin;
                double f = roll.current() * basisSin + pitch.current() * basisCos;
                // 床面角度已经在床轴上限幅，转回身体坐标后不可再按站立轴裁剪。
                if (!maid.isSleeping()) {
                    r = Mth.clamp(r, -rollLimit, rollLimit);
                    f = Mth.clamp(f, -pitchLimit, pitchLimit);
                }
                double hx = sample(pelvisRight, false), hz = sample(pelvisForward, false);
                double hr = hx * basisCos - hz * basisSin, hf = hx * basisSin + hz * basisCos;
                double vx = pelvisRight == null ? 0 : pelvisRight.velocity();
                double vz = pelvisForward == null ? 0 : pelvisForward.velocity();
                // 水平骨盆位移换成髋高上的等效倾角，只作为落脚预测和尾根加速度的输入。
                double inverseHeight = 1 / Math.max(.25, maid.getBbHeight() * .50);
                legs.tick(maid, frame, r + hr * inverseHeight, f + hf * inverseHeight,
                        (roll.velocity() + vx * inverseHeight) * basisCos - (pitch.velocity() + vz * inverseHeight) * basisSin,
                        (roll.velocity() + vx * inverseHeight) * basisSin + (pitch.velocity() + vz * inverseHeight) * basisCos);
                lastRight = shownRight;
                lastForward = shownForward;
                previousSeatClearance = seatClearance;
                boolean seated = profile == ImpactResponseProfile.SITTING || profile == ImpactResponseProfile.SACK_SITTING;
                seatClearance = seated ? seatedClearance(maid, yaw, r + hr * inverseHeight, f + hf * inverseHeight) : 1;
                shownRight = supported(r, Mth.clamp(legs.supportRight(), -rollLimit, rollLimit)) * seatClearance;
                shownForward = supported(f, Mth.clamp(legs.supportForward(), -pitchLimit, pitchLimit)) * seatClearance;
                var suspended = hold != null && hold.suspendedPose() ? hold.suspension : null;
                tails.tick(maid, frame, shownRight + hr * inverseHeight * seatClearance + (suspended == null ? 0 : suspended.right),
                        shownForward + hf * inverseHeight * seatClearance + (suspended == null ? 0 : suspended.forward), suspended);
            }
            tick = frame;
        } while (tick < now);
        previous = pose(lastRight, lastForward, headRoll.previous(), headPitch.previous(), true);
        current = pose(shownRight, shownForward, headRoll.current(), headPitch.current(), false);
        if (sprintBalance != null) {
            if (sprintBalance.done(now) || (profile != ImpactResponseProfile.STANDING && profile != ImpactResponseProfile.WALKING))
                sprintBalance = null;
            else {
                double headLimit = Math.toRadians(CollisionReactionConfig.HEAD.get());
                double armLimit = CollisionReactionConfig.ARMS.get() ? Math.toRadians(CollisionReactionConfig.ARM_SPREAD.get()) : 0;
                previous = sprintBalance.add(previous, now - 1, yaw, rollLimit, pitchLimit, headLimit, armLimit, legs.travelPose());
                current = sprintBalance.add(current, now, yaw, rollLimit, pitchLimit, headLimit, armLimit, legs.travelPose());
            }
        }
        if (neck != null) neck.orientation(basisCos, basisSin, seatClearance);
        if (trace != null) trace.step(now, current, roll.velocity(), pitch.velocity());
    }

    /**
     * 只在受力的坐姿检测上身偏向的一侧，以肩部和头部两条短射线约束近墙倾斜。
     */
    private double seatedClearance(EntityMaid maid, float yaw, double right, double forward) {
        double angle = Math.hypot(right, forward);
        if (angle < .001) return 1;
        double radians = Math.toRadians(yaw), c = Math.cos(radians), s = Math.sin(radians);
        double x = (-c * right - s * forward) / angle, z = (-s * right + c * forward) / angle;
        double radius = maid.getBbWidth() * .5;
        double displacement = Math.sin(angle) * maid.getBbHeight() * .55 + offsetLimit;
        double margin = .015;
        double length = radius + displacement + margin;
        double available = displacement;
        for (int i = 0; i < 2; i++) {
            var start = maid.position().add(0, maid.getBbHeight() * (i == 0 ? .64 : .87), 0);
            var end = start.add(x * length, 0, z * length);
            var block = maid.level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, maid));
            if (block.getType() == HitResult.Type.BLOCK)
                available = Math.min(available, start.distanceTo(block.getLocation()) - radius - margin);
        }
        return Mth.clamp(available / displacement, 0, 1);
    }

    private static double supported(double angle, double support) {
        if (support == 0 || (angle * support < 0 && Math.abs(angle) >= Math.toRadians(.25))) return angle;
        return Math.abs(angle) >= Math.abs(support) ? angle : support;
    }

    @SubscribeEvent
    public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        if (ACTIVE.isEmpty() || Minecraft.getInstance().isPaused()) return;
        var level = Minecraft.getInstance().level;
        if (level == null || !CollisionReactionConfig.ENABLED.get()) {
            ACTIVE.clear();
            return;
        }
        long now = level.getGameTime();
        ACTIVE.entrySet().removeIf(e -> {
            var s = e.getValue();
            if (!(level.getEntity(s.entityId) instanceof EntityMaid maid) || !maid.getUUID().equals(e.getKey()))
                return true;
            String reason = CollisionReactionGuard.blockReason(maid);
            if (reason != null || now < s.tick || now - s.tick > MAX_AGE) {
                if (s.trace != null) s.trace.finish(reason == null ? "时钟不连续" : reason);
                return true;
            }
            s.advanceTo(maid, now);
            boolean done = s.sprintBalance == null && s.hold == null && s.pending.isEmpty() && !s.legs.active() && s.tails.resting() && s.armBalance.resting() && s.roll.resting() && s.pitch.resting()
                    && s.headRoll.resting() && s.headPitch.resting() && (s.twist == null || s.twist.resting())
                    && (s.headTwist == null || s.headTwist.resting())
                    && (s.neck == null || s.neck.resting()) && s.limbs == null
                    && (s.pelvisRight == null || s.pelvisRight.resting() && s.pelvisForward.resting());
            if (done && s.trace != null) s.trace.finish("已回稳");
            return done;
        });
    }

    void pipeline(EntityMaid maid, String backend, int upperBones, int restoreChecks, boolean failedRestore, String contacts) {
        if (trace == null) return;
        String action = com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData.activeAction(maid);
        String expression = com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData.effectiveExpression(maid);
        trace.base = "基础姿态 " + backend + " " + (maid.isYsmModel() ? maid.getYsmModelId() : maid.getModelId()) + (maid.animationId == 0 ? "" : " / TLM #" + maid.animationId) + " / " + (action.isEmpty() ? "模型动画" : action)
                + (expression.isEmpty() ? "" : " + " + expression) + "；有效上身骨 " + upperBones + "；受力姿态 " + profile + "；尾部权重 " + profile.tailGain();
        trace.constraints = contacts;
        trace.restore = failedRestore ? "检测到写回残留" : restoreChecks == 0 ? "待首次回读" : "逐分量回读一致（" + restoreChecks + " 次）";
    }

    boolean regionalImpact() {
        return pelvisRight != null;
    }

    HeadPhysicsState neck() {
        return neck == null || neck.resting() ? null : neck;
    }

    @javax.annotation.Nullable
    public static HeadPhysicsState.Debug headDebug(EntityMaid maid) {
        var state = active(maid);
        return state == null || state.neck() == null ? null : state.neck.debug();
    }

    static void noteConstraints(EntityMaid maid, int mask) {
        var state = active(maid);
        if (state != null) {
            state.constraintMask = mask;
            state.constraintTick = maid.level().getGameTime();
        }
    }

    public static String constraintSummary(EntityMaid maid) {
        var state = active(maid);
        return state == null || state.constraintMask < 0 || state.constraintTick < maid.level().getGameTime() - 1
                ? null : PoseContactRig.constraintNames(state.constraintMask);
    }

    static ClientCollisionTrace trace(UUID id) {
        var state = ACTIVE.get(id);
        return state == null ? null : state.trace;
    }

    static void partsDebug(EntityMaid maid, String readback) {
        var s = ACTIVE.get(maid.getUUID());
        if (s != null && s.trace != null) s.trace.arms = s.armBalance.debug() + "  " + readback;
    }

    static CollisionForceState active(EntityMaid maid) {
        return ACTIVE.get(maid.getUUID());
    }

    public static CollisionTailDynamics tails(EntityMaid maid) {
        var state = active(maid);
        return state == null ? null : state.tails;
    }

    static void appendParts(java.util.List<String> lines, UUID id) {
        var state = ACTIVE.get(id);
        if (state == null) return;
        lines.add(state.legs.debug());
        String[] groups = state.tails.diagnostics().split(" (?=[^ ]*\\[)");
        for (int i = 0; i < groups.length; i += 3)
            lines.add(String.join(" ", java.util.Arrays.copyOfRange(groups, i, Math.min(i + 3, groups.length))));
    }

    static void clearModels() {
        ACTIVE.clear();
    }

    public static boolean hasActive() {
        return !ACTIVE.isEmpty();
    }

    public static boolean wantsReport(EntityMaid maid) {
        var s = ACTIVE.get(maid.getUUID());
        return s != null && s.trace != null && s.trace.needsFrame(maid.level().getGameTime());
    }

    public static void applied(EntityMaid maid, String backend, String applied, String blocked,
                               float roll, float pitch, float headLag, boolean overwritten) {
        var s = ACTIVE.get(maid.getUUID());
        if (s != null && s.trace != null) s.trace.output(maid.level().getGameTime(), backend, applied, blocked,
                roll, pitch, headLag, overwritten);
    }

    public static Pose sample(EntityMaid maid, float partialTick) {
        var s = ACTIVE.get(maid.getUUID());
        if (s == null || s.entityId != maid.getId() || CollisionReactionGuard.blocked(maid)) return null;
        float partial = Mth.clamp(partialTick, 0, 1);
        var pose = s.previous.interpolate(s.current, partial);
        return s.hold != null && s.hold.suspendedPose() ? s.hold.suspension.bend(pose, partial) : pose;
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) {
            ACTIVE.remove(maid.getUUID());
            LAST_MANUAL.remove(maid);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE.clear();
        LAST_MANUAL.clear();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel) {
            ACTIVE.clear();
            LAST_MANUAL.clear();
        }
    }
}
