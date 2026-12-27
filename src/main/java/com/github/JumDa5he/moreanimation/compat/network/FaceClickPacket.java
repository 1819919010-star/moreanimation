package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

public record FaceClickPacket(SessionInput.Sample sample, byte phase, float x, float y) implements SessionInput {
    public static final byte PRESS = 0, RELEASE = 1, CANCEL = 2;

    public FaceClickPacket(FriendlyByteBuf buf) {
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
        FaceInteractionEvent.receiveClick(player, this);
    }
}
