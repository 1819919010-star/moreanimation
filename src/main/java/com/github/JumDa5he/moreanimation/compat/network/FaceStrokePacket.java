package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

public record FaceStrokePacket(SessionInput.Sample sample, byte phase, float x, float y) implements SessionInput {
    public static final byte START = 0, MOVE = 1, END = 2;

    public FaceStrokePacket(FriendlyByteBuf buf) {
        this(new Sample(buf), buf.readByte(), buf.readFloat(), buf.readFloat());
    }

    public void encode(FriendlyByteBuf buf) {
        sample.encode(buf);
        buf.writeByte(phase);
        buf.writeFloat(x);
        buf.writeFloat(y);
    }

    @Override
    public void apply(ServerPlayer player) {
        FaceInteractionEvent.receiveStroke(player, this);
    }
}
