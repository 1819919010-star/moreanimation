package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.network.AnimationSyncPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidVisualSettingsPacket;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeServer;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 晚加入与重新追踪共用同一发送顺序。客户端按序消费，先建立会话和形态再绑定姿态。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class MaidTracking {
    private MaidTracking() {
    }

    @SubscribeEvent
    public static void start(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)) return;
        if (event.getTarget() instanceof EntityMaid maid && !maid.isRemoved() && maid.level() == viewer.level()) {
            syncMaid(viewer, maid);
        } else if (event.getTarget() instanceof ServerPlayer partner) {
            // 牵手的玩家和女仆可能先后进入同一观察者的可见范围。
            StandingHandEvent.syncPartner(viewer, partner);
        }
    }

    private static void syncMaid(ServerPlayer viewer, EntityMaid maid) {
        var kind = InteractionAnimationGuard.syncTracking(viewer, maid);
        // 形态包晚到会让静止尾姿被误判为换肤。不能依赖多个同优先级监听器的注册顺序。
        PacketDistributor.sendToPlayer(viewer, new MaidVisualSettingsPacket(maid));
        PacketDistributor.sendToPlayer(viewer, MaidAnimationData.expressionPacket(maid));
        if (MaidAnimationData.isActive(maid)) PacketDistributor.sendToPlayer(viewer, new AnimationSyncPacket(maid));

        switch (kind) {
            case FACE -> FaceInteractionEvent.syncPose(viewer, maid);
            case TAIL -> TailDragInteractionEvent.syncPose(viewer, maid);
            case HAND -> StandingHandEvent.syncTracking(viewer, maid);
            case GROOM_WAITING, GROOMING -> GroomingSession.syncTracking(viewer, maid);
            case null, default -> {
                // 这些互动的可见姿态已包含在身体和表情快照中。
            }
        }

        // 局部受力与生理反应可以同时存在，独立补发各自仍有效的部分。
        SustainedForceSessions.syncTracking(viewer, maid);
        FaceInteractionEvent.syncFeedback(viewer, maid);
        CryingEvent.syncTracking(viewer, maid);
        FaceCakeServer.syncTracking(viewer, maid);
        MoodVisualController.syncTracking(viewer, maid);
    }
}
