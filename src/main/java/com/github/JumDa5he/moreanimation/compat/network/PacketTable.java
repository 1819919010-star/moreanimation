package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.collision.CollisionContactDebugPacket;
import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeRequestPacket;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeSyncPacket;
import com.github.JumDa5he.moreanimation.moodvfx.ManualCryingPacket;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualPacket;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 编号只追加，不受注册先后影响。26 至 29 保留，45 用于读取早期的独立动作快照。
 */
final class PacketTable {
    record Type<T>(int id, boolean toServer, Class<T> type, BiConsumer<T, FriendlyByteBuf> encode,
                   Function<FriendlyByteBuf, T> decode, BiConsumer<T, Supplier<NetworkEvent.Context>> handle) {
        void register(SimpleChannel channel) {
            var direction = toServer ? NetworkDirection.PLAY_TO_SERVER : NetworkDirection.PLAY_TO_CLIENT;
            channel.registerMessage(id, type, encode, decode, handle, Optional.of(direction));
        }
    }

    private PacketTable() {
    }

    private static <T extends ServerCommand> Type<T> server(int id, Class<T> type, Function<FriendlyByteBuf, T> decoder) {
        return new Type<>(id, true, type, ServerCommand::encode, decoder, ServerCommand::handle);
    }

    private static <T> Type<T> client(int id, Class<T> type, BiConsumer<T, FriendlyByteBuf> encoder,
                                      Function<FriendlyByteBuf, T> decoder, BiConsumer<T, Supplier<NetworkEvent.Context>> handler) {
        return new Type<>(id, false, type, encoder, decoder, handler);
    }

    static final List<Type<?>> TYPES = List.of(
            // 旧触发器和兼容消息
            client(0, HuggingSyncPacket.class, HuggingSyncPacket::encode, HuggingSyncPacket::new, HuggingSyncPacket::handle),
            client(1, TailPullSyncPacket.class, TailPullSyncPacket::encode, TailPullSyncPacket::new, TailPullSyncPacket::handle),
            client(2, KowtowSyncPacket.class, KowtowSyncPacket::encode, KowtowSyncPacket::new, KowtowSyncPacket::handle),
            client(3, PraySyncPacket.class, PraySyncPacket::encode, PraySyncPacket::new, PraySyncPacket::handle),
            client(4, CleanTailSyncPacket.class, CleanTailSyncPacket::encode, CleanTailSyncPacket::new, CleanTailSyncPacket::handle),
            server(5, TailPullTriggerPacket.class, TailPullTriggerPacket::new),
            client(6, EarPullSyncPacket.class, EarPullSyncPacket::encode, EarPullSyncPacket::new, EarPullSyncPacket::handle),
            server(7, EarPullTriggerPacket.class, EarPullTriggerPacket::new),
            // 终端、动作和形态
            server(8, ExpressionPacket.class, ExpressionPacket::new),
            client(9, AnimationSyncPacket.class, AnimationSyncPacket::encode, AnimationSyncPacket::new, AnimationSyncPacket::handle),
            server(10, TerminalControlPacket.class, TerminalControlPacket::new),
            client(11, TerminalDataPacket.class, TerminalDataPacket::encode, TerminalDataPacket::new, TerminalDataPacket::handle),
            client(12, MaidVisualSettingsPacket.class, MaidVisualSettingsPacket::encode, MaidVisualSettingsPacket::new, MaidVisualSettingsPacket::handle),
            // 玩尾、表情和玩脸
            server(13, TailInteractionRequestPacket.class, TailInteractionRequestPacket::new),
            client(14, TailInteractionSessionPacket.class, TailInteractionSessionPacket::encode, TailInteractionSessionPacket::new, TailInteractionSessionPacket::handle),
            server(15, TailPoseUpdatePacket.class, TailPoseUpdatePacket::new),
            client(16, TailPoseSyncPacket.class, TailPoseSyncPacket::encode, TailPoseSyncPacket::new, TailPoseSyncPacket::handle),
            client(17, ExpressionSyncPacket.class, ExpressionSyncPacket::encode, ExpressionSyncPacket::new, ExpressionSyncPacket::handle),
            server(18, FaceInteractionRequestPacket.class, FaceInteractionRequestPacket::new),
            client(19, FaceInteractionSessionPacket.class, FaceInteractionSessionPacket::encode, FaceInteractionSessionPacket::new, FaceInteractionSessionPacket::handle),
            server(20, FacePoseUpdatePacket.class, FacePoseUpdatePacket::new),
            client(21, FacePoseSyncPacket.class, FacePoseSyncPacket::encode, FacePoseSyncPacket::new, FacePoseSyncPacket::handle),
            server(22, FaceClickPacket.class, FaceClickPacket::new),
            client(23, FaceClickSyncPacket.class, FaceClickSyncPacket::encode, FaceClickSyncPacket::new, FaceClickSyncPacket::handle),
            server(24, FaceStrokePacket.class, FaceStrokePacket::new),
            client(25, SlapFeedbackPacket.class, SlapFeedbackPacket::encode, SlapFeedbackPacket::new, SlapFeedbackPacket::handle),
            // 牵手、保护和梳毛
            client(30, StandingHandStatePacket.class, StandingHandStatePacket::encode, StandingHandStatePacket::new, StandingHandStatePacket::handle),
            server(31, StandingHandCancelPacket.class, StandingHandCancelPacket::new),
            client(32, InteractionGuardPacket.class, InteractionGuardPacket::encode, InteractionGuardPacket::new, InteractionGuardPacket::handle),
            client(33, GroomingPacket.class, GroomingPacket::encode, GroomingPacket::new, GroomingPacket::handle),
            server(34, GroomingInput.class, GroomingInput::new),
            client(35, GroomingBrushPacket.class, GroomingBrushPacket::encode, GroomingBrushPacket::new, GroomingBrushPacket::handle),
            client(36, GroomingTailPacket.class, GroomingTailPacket::encode, GroomingTailPacket::new, GroomingTailPacket::handle),
            client(37, CryingSyncPacket.class, CryingSyncPacket::encode, CryingSyncPacket::new, CryingSyncPacket::handle),
            client(38, FaceFeedbackPacket.class, FaceFeedbackPacket::encode, FaceFeedbackPacket::new, FaceFeedbackPacket::handle),
            server(39, GroomingPartsPacket.class, GroomingPartsPacket::new),
            server(40, GroomingContactPacket.class, GroomingContactPacket::new),
            // 蛋糕、情绪和动作兼容快照
            server(41, FaceCakeRequestPacket.class, FaceCakeRequestPacket::new),
            client(42, FaceCakeSyncPacket.class, FaceCakeSyncPacket::encode, FaceCakeSyncPacket::new, FaceCakeSyncPacket::handle),
            client(43, MoodVisualPacket.class, MoodVisualPacket::encode, MoodVisualPacket::new, MoodVisualPacket::handle),
            server(44, ManualCryingPacket.class, ManualCryingPacket::new),
            client(45, AmbientBodySnapshotPacket.class, AmbientBodySnapshotPacket::encode, AmbientBodySnapshotPacket::new, AmbientBodySnapshotPacket::handle),
            // 碰撞、梳毛接触和持续施力
            client(46, CollisionImpactPacket.class, CollisionImpactPacket::encode, CollisionImpactPacket::new, CollisionImpactPacket::handle),
            client(47, CollisionContactDebugPacket.class, CollisionContactDebugPacket::encode, CollisionContactDebugPacket::new, CollisionContactDebugPacket::handle),
            client(48, GroomingBrushContactSyncPacket.class, GroomingBrushContactSyncPacket::encode, GroomingBrushContactSyncPacket::new, GroomingBrushContactSyncPacket::handle),
            server(49, ActivePushPullRequestPacket.class, ActivePushPullRequestPacket::new),
            server(50, ForceSessionBeginPacket.class, ForceSessionBeginPacket::new),
            server(51, ForceSessionUpdatePacket.class, ForceSessionUpdatePacket::new),
            server(52, ForceSessionEndPacket.class, ForceSessionEndPacket::new),
            client(53, ForceSessionSyncPacket.class, ForceSessionSyncPacket::encode, ForceSessionSyncPacket::new, ForceSessionSyncPacket::handle),
            server(54, TailStepRequestPacket.class, TailStepRequestPacket::new),
            server(55, TailStepContactPacket.class, TailStepContactPacket::new),
            client(56, TailStepSyncPacket.class, TailStepSyncPacket::encode, TailStepSyncPacket::new, TailStepSyncPacket::handle),
            server(57, FlickRequestPacket.class, FlickRequestPacket::new),
            server(58, HandGesturePacket.class, HandGesturePacket::new),
            client(59, HandMotionPacket.class, HandMotionPacket::encode, HandMotionPacket::new, HandMotionPacket::handle),
            server(60, BlanketPullPacket.class, BlanketPullPacket::new),
            server(61, HairPullPacket.class, HairPullPacket::new)
    );
}
