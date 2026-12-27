package com.github.JumDa5he.moreanimation.sack;

import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 服务端只在受力、阶段切换时发布快照。所有观察者使用世界刻重建同一条运动曲线。 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class SackPhysics {
    public static final float THRESHOLD = 1.48f;
    private static final float STRONG = .97f, LYING_ANGLE = 86f;
    private static final int FALL_TICKS = 9, RISE_TICKS = 16, STAGGER_TICKS = 14, DECAY_TICKS = 60;
    public enum Phase { STABLE, STAGGERING, FALLING, LYING, RECOVERING }
    private static final Phase[] PHASES = Phase.values();
    public static final Snapshot IDLE = new Snapshot(Phase.STABLE, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

    public interface Access {
        Snapshot moreanimation$balance();
        void moreanimation$setBalance(CompoundTag data);
        boolean moreanimation$acceptImpulse(long sequence);
    }

    public record Snapshot(Phase phase, long start, float startAngle, float startYaw, float targetYaw,
                           float strength, float accumulated, long lastHit, long eventId, float width, float height) {
        public boolean groundedPose() {
            return phase == Phase.LYING || phase == Phase.RECOVERING || phase == Phase.FALLING && startAngle > 30;
        }
        private double progress(double time) {
            int duration = phase == Phase.RECOVERING ? RISE_TICKS : FALL_TICKS;
            return Mth.clamp((time - start) / duration, 0., 1.);
        }
        private double smooth(double time) {
            double t = progress(time);
            return t * t * (3 - 2 * t);
        }
        public float angle(double time) {
            return switch (phase) {
                case FALLING -> Mth.lerp((float)smooth(time), startAngle, LYING_ANGLE);
                case LYING -> LYING_ANGLE;
                case RECOVERING -> Mth.lerp((float)smooth(time), startAngle, 0);
                default -> 0;
            };
        }
        public float yaw(double time) {
            return phase == Phase.FALLING ? Mth.rotLerp((float)smooth(time), startYaw, targetYaw) : targetYaw;
        }
        public float velocity(double time) {
            if (phase != Phase.FALLING && phase != Phase.RECOVERING) return 0;
            double t = progress(time);
            return (float)(6*t*(1-t) * (phase == Phase.FALLING
                    ? (LYING_ANGLE-startAngle) / FALL_TICKS : -startAngle / RISE_TICKS));
        }
        public float instability(double time) {
            return (float)(accumulated * Math.exp(-Math.max(0, time-lastHit) / DECAY_TICKS));
        }
        private Snapshot phase(Phase next, long now) {
            return new Snapshot(next, now, angle(now), yaw(now), targetYaw, strength,
                    next == Phase.RECOVERING ? 0 : accumulated, lastHit, eventId, width, height);
        }
        public CompoundTag encode() {
            CompoundTag t = new CompoundTag();
            if (this == IDLE) return t;
            t.putByte("Phase", (byte)phase.ordinal()); t.putLong("Start", start);
            t.putFloat("Angle", startAngle); t.putFloat("FromYaw", startYaw); t.putFloat("Yaw", targetYaw);
            t.putFloat("Strength", strength); t.putFloat("Balance", accumulated);
            t.putLong("Hit", lastHit); t.putLong("Event", eventId);
            t.putFloat("Width", width); t.putFloat("Height", height);
            return t;
        }
    }

    private SackPhysics() {}

    public static Snapshot decode(CompoundTag tag) {
        int id = tag.getByte("Phase");
        if (tag.isEmpty() || id < 0 || id >= PHASES.length) return IDLE;
        float angle = tag.getFloat("Angle"), from = tag.getFloat("FromYaw"), yaw = tag.getFloat("Yaw");
        float w = tag.getFloat("Width"), h = tag.getFloat("Height");
        float impulse = tag.getFloat("Strength"), balance = tag.getFloat("Balance");
        if (!Float.isFinite(from) || !Float.isFinite(yaw) || !Float.isFinite(angle) || !Float.isFinite(w)
                || !Float.isFinite(h) || !Float.isFinite(impulse) || !Float.isFinite(balance) || w <= 0 || h <= 0) return IDLE;
        return new Snapshot(PHASES[id], tag.getLong("Start"), Mth.clamp(angle, 0, LYING_ANGLE),
                Mth.wrapDegrees(from), Mth.wrapDegrees(yaw), Mth.clamp(impulse, 0, 1),
                Mth.clamp(balance, 0, THRESHOLD), tag.getLong("Hit"), tag.getLong("Event"), w, h);
    }

    public static Snapshot of(EntityMaid maid) {
        if (!(maid instanceof Access data)) return IDLE;
        Snapshot s = data.moreanimation$balance();
        return s == null ? IDLE : s;
    }

    public static float restHeight(EntityMaid maid) {
        Snapshot s = of(maid);
        return s.groundedPose() ? s.height : maid.getBbHeight();
    }

    public static float restWidth(EntityMaid maid) {
        Snapshot s = of(maid);
        return s.groundedPose() ? s.width : maid.getBbWidth();
    }

    private static void set(EntityMaid maid, Snapshot s) {
        ((Access)maid).moreanimation$setBalance(s.encode());
    }

    public static void impact(EntityMaid maid, CollisionImpactPacket hit) {
        if (!(maid.level() instanceof ServerLevel) || !MaidSackState.of(maid).active() || !SackConfig.EXTERNAL_IMPACT.get()
                || !maid.isAlive() || maid.isRemoved() || maid.isSleeping() || maid.isPassenger()) return;
        if (!(hit.strength() > 0) || !Float.isFinite(hit.basisYaw())) return;
        double a = Math.toRadians(hit.basisYaw());
        double x = -hit.right()*Math.cos(a) - hit.forward()*Math.sin(a);
        double z = -hit.right()*Math.sin(a) + hit.forward()*Math.cos(a);
        double horizontal = Math.hypot(x, z);
        if (!Double.isFinite(horizontal) || horizontal < .01 || !((Access)maid).moreanimation$acceptImpulse(hit.sequence())) return;
        float yaw = (float)Math.toDegrees(Math.atan2(-x, z));
        float torque = (float)Math.hypot(hit.torqueRight(), hit.torqueForward());
        float lateral = (float)(Mth.clamp(hit.strength(), 0, 1) * Math.min(1, horizontal));
        float impulse = lateral * (1 + .12f * Math.min(1, torque));
        applyPressure(maid, yaw, lateral, impulse, hit.strength(), hit.sequence());
    }

    /** 长按积累的是压力随时间的积分，仅隔数刻更新一次失衡；横卧后的地面响应由姿态层继续处理。 */
    public static void sustained(EntityMaid maid, double x, double z, float integrated) {
        if (!(maid.level() instanceof ServerLevel) || !MaidSackState.of(maid).active()
                || !SackConfig.EXTERNAL_IMPACT.get() || !maid.isAlive() || maid.isRemoved()
                || maid.isSleeping() || maid.isPassenger() || !Float.isFinite(integrated) || integrated <= 0) return;
        Snapshot old = of(maid);
        double magnitude = Math.hypot(x, z);
        if (!Double.isFinite(magnitude) || magnitude < .01
                || (old.phase != Phase.STABLE && old.phase != Phase.STAGGERING)) return;
        float yaw = (float)Math.toDegrees(Math.atan2(-x, z));
        applyPressure(maid, yaw, 0, Math.min(THRESHOLD, integrated), (float)Math.min(1, magnitude), old.eventId);
    }

    private static void applyPressure(EntityMaid maid, float yaw, float lateral, float impulse, float strength, long eventId) {
        Snapshot old = of(maid);
        long now = maid.level().getGameTime();
        float width = restWidth(maid), height = restHeight(maid);
        float accumulated = old.instability(now);
        Phase next = old.phase;
        float from = old.startYaw, to = old.targetYaw, angle = old.startAngle;
        long start = old.start;
        if (next == Phase.STABLE || next == Phase.STAGGERING) {
            accumulated = Math.min(THRESHOLD, accumulated + impulse);
            next = maid.onGround() && (lateral >= STRONG || accumulated >= THRESHOLD) ? Phase.FALLING : Phase.STAGGERING;
            from = to = yaw;
            start = now;
            angle = 0;
        } else if (next == Phase.RECOVERING && lateral >= STRONG) {
            next = Phase.FALLING;
            from = old.yaw(now);
            to = yaw;
            angle = old.angle(now);
            start = now;
        }
        set(maid, new Snapshot(next, start, angle, from, to, strength, accumulated, now,
                eventId, width, height));
    }

    private static boolean roomToRise(EntityMaid maid, Snapshot s) {
        double half = s.width * .5;
        AABB box = new AABB(maid.getX()-half, maid.getY()+.001, maid.getZ()-half,
                maid.getX()+half, maid.getY()+s.height, maid.getZ()+half);
        return !maid.level().getBlockCollisions(maid,box).iterator().hasNext();
    }

    static boolean rise(EntityMaid maid) {
        Snapshot s = of(maid);
        if (s.phase != Phase.LYING || !roomToRise(maid,s)) return false;
        set(maid,s.phase(Phase.RECOVERING,maid.level().getGameTime()));
        return true;
    }

    @SubscribeEvent
    public static void tick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof EntityMaid maid) || maid.level().isClientSide()) return;
        Snapshot s = of(maid);
        if (s == IDLE || s.phase == Phase.STABLE || s.phase == Phase.LYING) return;
        long now = maid.level().getGameTime(), elapsed = now - s.start;
        if (s.phase == Phase.STAGGERING && elapsed >= STAGGER_TICKS) set(maid,s.phase(Phase.STABLE, now));
        else if (s.phase == Phase.FALLING && elapsed >= FALL_TICKS) set(maid,s.phase(Phase.LYING,now));
        else if (s.phase == Phase.RECOVERING && elapsed >= RISE_TICKS) {
            if (roomToRise(maid,s)) set(maid,IDLE);
            else set(maid,new Snapshot(Phase.FALLING, now, 0, s.targetYaw, s.targetYaw,
                    s.strength, 0, s.lastHit, s.eventId, s.width, s.height));
        }
    }

    @SubscribeEvent
    public static void size(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof EntityMaid maid)) return;
        Snapshot s = of(maid);
        if (!s.groundedPose()) return;
        // 保持原版水平推挤半径，降低站立空间占用；沿朝向伸出的袋身另用交互代理。
        float height = Math.min(s.height, s.width * 1.38f);
        event.setNewSize(EntityDimensions.fixed(s.width, height));
        event.setNewEyeHeight(height * .82f);
    }
}

