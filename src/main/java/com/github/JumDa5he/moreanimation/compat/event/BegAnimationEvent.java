package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class BegAnimationEvent {
    private static final int SESSION_DURATION = 72_000;
    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    private BegAnimationEvent() {
    }

    public static void serverTick(EntityMaid maid) {
        if (maid.level().isClientSide()) return;
        UUID maidId = maid.getUUID();
        Selection selection = SELECTIONS.get(maidId);
        if (!maid.isAlive() || maid.isRemoved() || !maid.isBegging()) {
            clear(maid);
            return;
        }
        if (selection != null && !selection.dimension().equals(maid.level().dimension())) {
            clear(maid);
            selection = null;
        }
        if (selection == null) {
            boolean useBeg2 = MaidAnimationData.isActive(maid, "beg2") || maid.getRandom().nextBoolean();
            selection = new Selection(maid.level().dimension(), useBeg2, 0);
            SELECTIONS.put(maidId, selection);
        }
        if (LeanLookEvent.isPlaying(maid) && maid.getOwner() instanceof Player owner
                && !LeanLookEvent.isTempting(maid, owner)) return;
        long now = maid.level().getGameTime();
        if (selection.beg2() && now >= selection.retryAt() && !MaidAnimationData.isActive(maid, "beg2")) {
            if (!MaidAnimationData.start(maid, "beg2", SESSION_DURATION, MaidAnimationData.PRIORITY_RANDOM, false)) {
                SELECTIONS.put(maidId, new Selection(maid.level().dimension(), true, now + 10));
            }
        }
    }

    private static void clear(EntityMaid maid) {
        SELECTIONS.remove(maid.getUUID());
        if (MaidAnimationData.isActive(maid, "beg2")) MaidAnimationData.stop(maid);
    }

    @SubscribeEvent
    public static void entityLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) clear(maid);
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        clear(event.maid());
    }

    @SubscribeEvent
    public static void serverStopping(ServerStoppingEvent event) {
        for (Map.Entry<UUID, Selection> entry : Map.copyOf(SELECTIONS).entrySet()) {
            ServerLevel level = event.getServer().getLevel(entry.getValue().dimension());
            if (level != null && level.getEntity(entry.getKey()) instanceof EntityMaid maid) clear(maid);
        }
        SELECTIONS.clear();
    }

    private record Selection(ResourceKey<Level> dimension, boolean beg2, long retryAt) {
    }
}
