package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.github.JumDa5he.moreanimation.hand.HandPoses;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

public record HandGesturePacket(HandMotion gesture) implements ServerCommand {
    public static final Type<HandGesturePacket> TYPE = new Type<>(ModResources.id("hand_gesture"));
    public static final StreamCodec<FriendlyByteBuf, HandGesturePacket> STREAM_CODEC =
            StreamCodec.ofMember(HandGesturePacket::encode, HandGesturePacket::new);

    @Override
    public Type<HandGesturePacket> type() {
        return TYPE;
    }

    public HandGesturePacket(FriendlyByteBuf buffer) {
        this(buffer.readEnum(HandMotion.class));
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeEnum(gesture);
    }

    @Override
    public boolean wellFormed() {
        return gesture.selectable();
    }

    @Override
    public void apply(ServerPlayer player) {
        HandPoses.choose(player, gesture);
    }
}
