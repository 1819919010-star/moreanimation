package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class BrokenLegEvent {
    private static final long DURATION_TICKS = 20L * 20L;
    private static final double MOVEMENT_EPSILON_SQR = 1.0E-5D;
    private static final Map<UUID, State> STATES = new HashMap<>();

    private BrokenLegEvent() {
    }

    static void begin(EntityMaid maid) {
        long expiresAt = maid.level().getGameTime() + DURATION_TICKS;
        State state = STATES.get(maid.getUUID());
        if (state == null || !state.dimension.equals(maid.level().dimension())) {
            state = new State(maid.level().dimension(), expiresAt, maid.getX(), maid.getZ());
            STATES.put(maid.getUUID(), state);
            switchPose(maid, state, false);
        } else {
            state.expiresAt = Math.max(state.expiresAt, expiresAt);
        }
    }

    public static boolean isMovementSlowed(EntityMaid maid) {
        State state = STATES.get(maid.getUUID());
        if (state != null) {
            return maid.isAlive() && !maid.isRemoved()
                    && state.dimension.equals(maid.level().dimension())
                    && maid.level().getGameTime() < state.expiresAt;
        }

        String action = MaidAnimationData.activeAction(maid);
        return maid.level().isClientSide()
                && ("fallen_broken_leg".equals(action) || "broken_leg_crawl".equals(action));
    }

    public static void serverTick(EntityMaid maid) {
        State state = STATES.get(maid.getUUID());
        if (state == null) {
            clearStaleState(maid);
            return;
        }
        if (!maid.isAlive() || maid.isRemoved() || !state.dimension.equals(maid.level().dimension())
                || maid.level().getGameTime() >= state.expiresAt) {
            finish(maid);
            return;
        }

        double dx = maid.getX() - state.lastX;
        double dz = maid.getZ() - state.lastZ;
        state.lastX = maid.getX();
        state.lastZ = maid.getZ();
        boolean moving = dx * dx + dz * dz > MOVEMENT_EPSILON_SQR;
        String expected = moving ? "broken_leg_crawl" : "fallen_broken_leg";
        if (maid.level().getGameTime() >= state.retry && (state.moving != moving || !MaidAnimationData.isActive(maid, expected))) {
            switchPose(maid, state, moving);
        }
    }

    private static void switchPose(EntityMaid maid, State state, boolean moving) {
        long now = maid.level().getGameTime();
        String active = MaidAnimationData.activeAction(maid);
        if (MaidAnimationData.activePriority(maid) >= MaidAnimationData.PRIORITY_INJURED
                && !"broken_leg_crawl".equals(active) && !"fallen_broken_leg".equals(active)) {
            state.retry = now + 5;
            return;
        }
        String action = moving ? "broken_leg_crawl" : "fallen_broken_leg";
        int remaining = (int) Math.max(1L, state.expiresAt - maid.level().getGameTime());
        if (MaidAnimationData.start(maid, action, remaining,
                MaidAnimationData.PRIORITY_INJURED, false)) {
            state.moving = moving;
            state.retry = now;
        } else state.retry = now + 5;
    }

    private static void finish(EntityMaid maid) {
        STATES.remove(maid.getUUID());
        clearStaleState(maid);
    }

    private static void clearStaleState(EntityMaid maid) {
        String action = MaidAnimationData.activeAction(maid);
        if ("fallen_broken_leg".equals(action) || "broken_leg_crawl".equals(action)) {
            MaidAnimationData.stop(maid);
        }
    }

    @SubscribeEvent
    public static void entityLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) finish(maid);
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        finish(event.maid());
    }

    @SubscribeEvent
    public static void serverStopping(ServerStoppingEvent event) {
        for (Map.Entry<UUID, State> entry : Map.copyOf(STATES).entrySet()) {
            ServerLevel level = event.getServer().getLevel(entry.getValue().dimension);
            if (level != null && level.getEntity(entry.getKey()) instanceof EntityMaid maid) finish(maid);
        }
        STATES.clear();
    }

    private static final class State {
        private final ResourceKey<Level> dimension;
        private long expiresAt, retry;
        private double lastX;
        private double lastZ;
        private boolean moving;

        private State(ResourceKey<Level> dimension, long expiresAt, double lastX, double lastZ) {
            this.dimension = dimension;
            this.expiresAt = expiresAt;
            this.lastX = lastX;
            this.lastZ = lastZ;
        }
    }
}
