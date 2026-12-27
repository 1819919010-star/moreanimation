package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

public record FacePoseUpdatePacket(SessionInput.Sample sample, FacePoseData pose) implements SessionInput {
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
