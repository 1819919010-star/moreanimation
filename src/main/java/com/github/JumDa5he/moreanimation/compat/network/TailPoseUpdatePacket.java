package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.TailDragInteractionEvent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

public record TailPoseUpdatePacket(SessionInput.Sample sample, TailPoseData pose,
                                   boolean overstretch) implements SessionInput {
    public TailPoseUpdatePacket(FriendlyByteBuf buf) {
        this(new Sample(buf), new TailPoseData(buf), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        sample.encode(buf);
        pose.encode(buf);
        buf.writeBoolean(overstretch);
    }

    @Override
    public void apply(ServerPlayer player) {
        TailDragInteractionEvent.receivePose(player, sample, pose, overstretch);
    }
}
