package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.collision.LiftSeat;
import com.github.JumDa5he.moreanimation.compat.animation.GameLostAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.groom.AutoGroomRequest;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.JumDa5he.moreanimation.sleepblanket.AutoMaidBlanket;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * 每个维度一次枚举。先恢复控制与既有状态，再选择新动作，最后推进双人会话。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class MaidTickPipeline {
    private MaidTickPipeline() {
    }

    @SubscribeEvent
    public static void endLevel(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        var maids = level.getEntities(EntityTypeTest.forClass(EntityMaid.class),
                maid -> maid.level() == level && !maid.isRemoved());
        for (var maid : maids) {
            PettingSession.tick(maid);
            MaidInteractionEvent.restoreControl(maid);
            long offset = now + maid.getId();
            boolean periodic = offset % 5 == 0;
            if (periodic) LiftSeat.retry(maid);
            AutoGroomRequest.serverTick(maid);
            MaidInteractionEvent.restoreBowPose(maid);
            BegAnimationEvent.serverTick(maid);
            BrokenLegEvent.serverTick(maid);
            AutoMaidBlanket.tick(maid);
            CryingEvent.tick(maid);
            EmotionStatusEvents.serverTick(maid);
            MaidAnimationData.serverTick(maid);
            MaidReactionEvent.serverTick(maid);
            MaidAmbientReactionEvent.serverTick(maid);
            LeanLookEvent.serverTick(maid);
            GameLostAnimation.serverTick(maid);
            ColdBiomeShiverEvent.serverTick(maid);
            ItemInteractionMoodEvent.serverTick(maid);
            MoodVisualController.serverTick(maid);
            PrayEvent.tick(maid, now);
            if (periodic && MaidInteractionEvent.availableForAutomaticInteraction(maid)) {
                MaidInteractionEvent.tickBowAndRefuse(maid);
                if (offset % 20 == 0) MaidInteractionEvent.tryAutoInteraction(maid, level);
            }
        }
        MaidInteractionEvent.tickSessions(level);
        LeanLookEvent.tickPlayers(level, maids);
    }
}
