package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.WeakHashMap;

/**
 * 两段承重移动共用原版的单次行走碰撞。目标为累计路程，原版挤推已产生的路程会先扣除。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class SprintStagger {
    public static final int STEP_TICKS = 8;
    private static final WeakHashMap<EntityMaid, Travel> ACTIVE = new WeakHashMap<>();

    private record Travel(long start, Vec3 origin, Vec3 direction, float stride) {
    }

    private SprintStagger() {
    }

    static float start(EntityMaid maid, float right, float forward, float yaw) {
        if (!ForceMovement.rootAllowed(maid) || SustainedForceSessions.controlled(maid)) return 0;
        long now = maid.level().getGameTime();
        Travel existing = ACTIVE.get(maid);
        if (existing != null && now - existing.start < 2 * STEP_TICKS + 2) return 0;
        double a = Math.toRadians(yaw), c = Math.cos(a), s = Math.sin(a);
        Vec3 direction = new Vec3(-c * right - s * forward, 0, -s * right + c * forward).normalize();
        float stride = Mth.clamp(maid.getBbHeight() * .205f, .22f, .34f);
        ACTIVE.put(maid, new Travel(now, maid.position(), direction, stride));
        return stride;
    }

    public static double phaseDistance(double age) {
        double phase = Mth.clamp((age - 1) / STEP_TICKS, 0, 2);
        int leg = (int) phase;
        double t = phase - leg;
        return leg + t * t * (3 - 2 * t);
    }

    public static Vec3 travel(EntityMaid maid, Vec3 original) {
        if (maid.level().isClientSide || ACTIVE.isEmpty()) return original;
        Travel trip = ACTIVE.get(maid);
        if (trip == null) return original;
        long age = maid.level().getGameTime() - trip.start;
        if (age < 0 || age > 2 * STEP_TICKS + 2 || !CollisionReactionConfig.ENABLED.get()
                || !ForceMovement.rootAllowed(maid) || SustainedForceSessions.controlled(maid)) {
            ACTIVE.remove(maid);
            return original;
        }
        double done = Math.max(0, maid.position().subtract(trip.origin).dot(trip.direction));
        double remaining = Math.max(0, trip.stride * phaseDistance(age) - done);
        // 原版分量和本轮托步合在同一次移动。保持重力、沿墙方向及与冲入方向相反的运动。
        double existing = Math.max(0, original.dot(trip.direction));
        Vec3 base = original.subtract(trip.direction.scale(Math.max(0, existing - remaining)));
        double extra = Math.min(.082, Math.max(0, remaining - existing));
        if (extra < .0001) return base;
        return base.add(RootMotion.safeStep(maid, base, trip.direction.scale(extra), extra));
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) ACTIVE.remove(maid);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        ACTIVE.clear();
    }
}
