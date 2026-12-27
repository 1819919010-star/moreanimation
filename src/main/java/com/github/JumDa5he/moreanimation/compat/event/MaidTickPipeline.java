package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.collision.LiftSeat;
import com.github.JumDa5he.moreanimation.compat.animation.GameLostAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.groom.AutoGroomRequest;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 每个维度一次枚举。先恢复控制与既有状态，再选择新动作，最后推进双人会话。
 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class MaidTickPipeline {
    private MaidTickPipeline() {
    }

    @SubscribeEvent
    public static void endLevel(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        var maids = level.getEntities(EntityTypeTest.forClass(EntityMaid.class),
                maid -> maid.level() == level && !maid.isRemoved());
        for (var maid : maids) {
            PettingSession.tick(maid);
            MaidInteractionEvent.restoreControl(maid);
            if ((now + maid.getId()) % 5 == 0) LiftSeat.retry(maid);
            AutoGroomRequest.serverTick(maid);
            MaidInteractionEvent.restoreBowPose(maid);
            BegAnimationEvent.serverTick(maid);
            BrokenLegEvent.serverTick(maid);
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
            if (maid.isAlive() && !MaidInteractionEvent.isMovementControlled(maid)) {
                if ((now + maid.getId()) % 5 == 0) MaidInteractionEvent.tickBowAndRefuse(maid);
                if ((now + maid.getId()) % 20 == 0) MaidInteractionEvent.tryAutoInteraction(maid, level);
            }
        }
        MaidInteractionEvent.tickSessions(level);
        LeanLookEvent.tickPlayers(level, maids);
    }
}
