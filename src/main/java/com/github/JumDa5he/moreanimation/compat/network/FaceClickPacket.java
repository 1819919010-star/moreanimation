package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

public record FaceClickPacket(SessionInput.Sample sample, byte phase, float x, float y) implements SessionInput {
    public static final Type<FaceClickPacket> TYPE = new Type<>(ModResources.id("face_click"));
    public static final StreamCodec<FriendlyByteBuf, FaceClickPacket> STREAM_CODEC =
            StreamCodec.ofMember(FaceClickPacket::encode, FaceClickPacket::new);

    @Override
    public Type<FaceClickPacket> type() {
        return TYPE;
    }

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
