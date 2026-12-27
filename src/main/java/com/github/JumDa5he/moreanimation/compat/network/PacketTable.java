package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.collision.CollisionContactDebugPacket;
import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeRequestPacket;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeSyncPacket;
import com.github.JumDa5he.moreanimation.moodvfx.ManualCryingPacket;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualPacket;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.List;

/**
 * 收发双方使用同一份注册表。类型、流向与编解码器在构建时逐项核对。
 */
final class PacketTable {
    private PacketTable() {
    }

    record Entry<P extends CustomPacketPayload>(Class<P> payload, CustomPacketPayload.Type<P> type,
                                                StreamCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                boolean toServer, IPayloadHandler<P> handler) {
        void register(PayloadRegistrar registrar, boolean client) {
            if (toServer) registrar.playToServer(type, codec, handler);
            else registrar.playToClient(type, codec, client ? handler : (packet, context) -> {
            });
        }
    }

    private static <P extends ServerCommand> Entry<P> server(Class<P> payload, CustomPacketPayload.Type<P> type,
                                                             StreamCodec<? super RegistryFriendlyByteBuf, P> codec) {
        return new Entry<>(payload, type, codec, true, ServerCommand::dispatch);
    }

    private static <P extends MaidSnapshot> Entry<P> snapshot(Class<P> payload, CustomPacketPayload.Type<P> type,
                                                              StreamCodec<? super RegistryFriendlyByteBuf, P> codec) {
        return client(payload, type, codec, MaidSnapshot::receive);
    }

    private static <P extends CustomPacketPayload> Entry<P> client(Class<P> payload, CustomPacketPayload.Type<P> type,
                                                                   StreamCodec<? super RegistryFriendlyByteBuf, P> codec, IPayloadHandler<P> handler) {
        return new Entry<>(payload, type, codec, false, handler);
    }

    static final List<Entry<?>> TYPES = List.of(
            server(ManualCryingPacket.class, ManualCryingPacket.TYPE, ManualCryingPacket.STREAM_CODEC),
            server(FaceCakeRequestPacket.class, FaceCakeRequestPacket.TYPE, FaceCakeRequestPacket.STREAM_CODEC),
            server(GroomingContactPacket.class, GroomingContactPacket.TYPE, GroomingContactPacket.STREAM_CODEC),
            server(GroomingPartsPacket.class, GroomingPartsPacket.TYPE, GroomingPartsPacket.STREAM_CODEC),
            server(GroomingInput.class, GroomingInput.TYPE, GroomingInput.STREAM_CODEC),
            server(StandingHandCancelPacket.class, StandingHandCancelPacket.TYPE, StandingHandCancelPacket.STREAM_CODEC),
            server(ActivePushPullRequestPacket.class, ActivePushPullRequestPacket.TYPE, ActivePushPullRequestPacket.STREAM_CODEC),
            server(ForceSessionBeginPacket.class, ForceSessionBeginPacket.TYPE, ForceSessionBeginPacket.STREAM_CODEC),
            server(ForceSessionUpdatePacket.class, ForceSessionUpdatePacket.TYPE, ForceSessionUpdatePacket.STREAM_CODEC),
            server(ForceSessionEndPacket.class, ForceSessionEndPacket.TYPE, ForceSessionEndPacket.STREAM_CODEC),
            server(TailPullTriggerPacket.class, TailPullTriggerPacket.TYPE, TailPullTriggerPacket.STREAM_CODEC),
            server(EarPullTriggerPacket.class, EarPullTriggerPacket.TYPE, EarPullTriggerPacket.STREAM_CODEC),
            server(ExpressionPacket.class, ExpressionPacket.TYPE, ExpressionPacket.STREAM_CODEC),
            server(TerminalControlPacket.class, TerminalControlPacket.TYPE, TerminalControlPacket.STREAM_CODEC),
            server(TailInteractionRequestPacket.class, TailInteractionRequestPacket.TYPE, TailInteractionRequestPacket.STREAM_CODEC),
            server(TailPoseUpdatePacket.class, TailPoseUpdatePacket.TYPE, TailPoseUpdatePacket.STREAM_CODEC),
            server(FaceInteractionRequestPacket.class, FaceInteractionRequestPacket.TYPE, FaceInteractionRequestPacket.STREAM_CODEC),
            server(FacePoseUpdatePacket.class, FacePoseUpdatePacket.TYPE, FacePoseUpdatePacket.STREAM_CODEC),
            server(FaceClickPacket.class, FaceClickPacket.TYPE, FaceClickPacket.STREAM_CODEC),
            server(FaceStrokePacket.class, FaceStrokePacket.TYPE, FaceStrokePacket.STREAM_CODEC),
            client(CollisionImpactPacket.class, CollisionImpactPacket.TYPE, CollisionImpactPacket.STREAM_CODEC, CollisionImpactPacket::handle),
            client(CollisionContactDebugPacket.class, CollisionContactDebugPacket.TYPE, CollisionContactDebugPacket.STREAM_CODEC, CollisionContactDebugPacket::handle),
            snapshot(GroomingBrushContactSyncPacket.class, GroomingBrushContactSyncPacket.TYPE, GroomingBrushContactSyncPacket.STREAM_CODEC),
            client(ForceSessionSyncPacket.class, ForceSessionSyncPacket.TYPE, ForceSessionSyncPacket.STREAM_CODEC, ForceSessionSyncPacket::handle),
            client(AmbientBodySnapshotPacket.class, AmbientBodySnapshotPacket.TYPE, AmbientBodySnapshotPacket.STREAM_CODEC, AmbientBodySnapshotPacket::handle),
            client(MoodVisualPacket.class, MoodVisualPacket.TYPE, MoodVisualPacket.STREAM_CODEC, MoodVisualPacket::handle),
            client(FaceCakeSyncPacket.class, FaceCakeSyncPacket.TYPE, FaceCakeSyncPacket.STREAM_CODEC, FaceCakeSyncPacket::handle),
            client(FaceFeedbackPacket.class, FaceFeedbackPacket.TYPE, FaceFeedbackPacket.STREAM_CODEC, FaceFeedbackPacket::handle),
            client(CryingSyncPacket.class, CryingSyncPacket.TYPE, CryingSyncPacket.STREAM_CODEC, CryingSyncPacket::handle),
            snapshot(GroomingPacket.class, GroomingPacket.TYPE, GroomingPacket.STREAM_CODEC),
            snapshot(GroomingBrushPacket.class, GroomingBrushPacket.TYPE, GroomingBrushPacket.STREAM_CODEC),
            snapshot(GroomingTailPacket.class, GroomingTailPacket.TYPE, GroomingTailPacket.STREAM_CODEC),
            snapshot(StandingHandStatePacket.class, StandingHandStatePacket.TYPE, StandingHandStatePacket.STREAM_CODEC),
            snapshot(InteractionGuardPacket.class, InteractionGuardPacket.TYPE, InteractionGuardPacket.STREAM_CODEC),
            client(HuggingSyncPacket.class, HuggingSyncPacket.TYPE, HuggingSyncPacket.STREAM_CODEC, LegacyInteractionFlag::receive),
            client(TailPullSyncPacket.class, TailPullSyncPacket.TYPE, TailPullSyncPacket.STREAM_CODEC, LegacyInteractionFlag::receive),
            client(KowtowSyncPacket.class, KowtowSyncPacket.TYPE, KowtowSyncPacket.STREAM_CODEC, LegacyInteractionFlag::receive),
            client(PraySyncPacket.class, PraySyncPacket.TYPE, PraySyncPacket.STREAM_CODEC, LegacyInteractionFlag::receive),
            client(CleanTailSyncPacket.class, CleanTailSyncPacket.TYPE, CleanTailSyncPacket.STREAM_CODEC, LegacyInteractionFlag::receive),
            client(EarPullSyncPacket.class, EarPullSyncPacket.TYPE, EarPullSyncPacket.STREAM_CODEC, LegacyInteractionFlag::receive),
            snapshot(AnimationSyncPacket.class, AnimationSyncPacket.TYPE, AnimationSyncPacket.STREAM_CODEC),
            snapshot(ExpressionSyncPacket.class, ExpressionSyncPacket.TYPE, ExpressionSyncPacket.STREAM_CODEC),
            snapshot(TerminalDataPacket.class, TerminalDataPacket.TYPE, TerminalDataPacket.STREAM_CODEC),
            snapshot(MaidVisualSettingsPacket.class, MaidVisualSettingsPacket.TYPE, MaidVisualSettingsPacket.STREAM_CODEC),
            snapshot(TailInteractionSessionPacket.class, TailInteractionSessionPacket.TYPE, TailInteractionSessionPacket.STREAM_CODEC),
            snapshot(TailPoseSyncPacket.class, TailPoseSyncPacket.TYPE, TailPoseSyncPacket.STREAM_CODEC),
            snapshot(FaceInteractionSessionPacket.class, FaceInteractionSessionPacket.TYPE, FaceInteractionSessionPacket.STREAM_CODEC),
            snapshot(FacePoseSyncPacket.class, FacePoseSyncPacket.TYPE, FacePoseSyncPacket.STREAM_CODEC),
            snapshot(FaceClickSyncPacket.class, FaceClickSyncPacket.TYPE, FaceClickSyncPacket.STREAM_CODEC),
            snapshot(SlapFeedbackPacket.class, SlapFeedbackPacket.TYPE, SlapFeedbackPacket.STREAM_CODEC),
            server(TailStepRequestPacket.class, TailStepRequestPacket.TYPE, TailStepRequestPacket.STREAM_CODEC),
            server(TailStepContactPacket.class, TailStepContactPacket.TYPE, TailStepContactPacket.STREAM_CODEC),
            client(TailStepSyncPacket.class, TailStepSyncPacket.TYPE, TailStepSyncPacket.STREAM_CODEC, TailStepSyncPacket::handle),
            server(BlanketPullPacket.class, BlanketPullPacket.TYPE, BlanketPullPacket.STREAM_CODEC),
            server(FlickRequestPacket.class, FlickRequestPacket.TYPE, FlickRequestPacket.STREAM_CODEC),
            server(HairPullPacket.class, HairPullPacket.TYPE, HairPullPacket.STREAM_CODEC),
            server(HandGesturePacket.class, HandGesturePacket.TYPE, HandGesturePacket.STREAM_CODEC),
            client(HandMotionPacket.class, HandMotionPacket.TYPE, HandMotionPacket.STREAM_CODEC, HandMotionPacket::handle)
    );
}
