package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

public record FacePoseUpdatePacket(SessionInput.Sample sample, FacePoseData pose) implements SessionInput {
    public static final Type<FacePoseUpdatePacket> TYPE = new Type<>(ModResources.id("face_pose_update"));
    public static final StreamCodec<FriendlyByteBuf, FacePoseUpdatePacket> STREAM_CODEC =
            StreamCodec.ofMember(FacePoseUpdatePacket::encode, FacePoseUpdatePacket::new);

    @Override
    public Type<FacePoseUpdatePacket> type() {
        return TYPE;
    }

    public FacePoseUpdatePacket(FriendlyByteBuf buf) {
        this(new Sample(buf), FacePoseData.read(buf));
    }

    public void encode(FriendlyByteBuf buf) {
        sample.encode(buf);
        pose.write(buf);
    }

    @Override
    public void apply(ServerPlayer player) {
        FaceInteractionEvent.receivePose(player, sample, pose);
    }
}
