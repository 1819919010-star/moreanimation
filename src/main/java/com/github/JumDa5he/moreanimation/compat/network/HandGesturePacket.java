package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.github.JumDa5he.moreanimation.hand.HandPoses;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

public record HandGesturePacket(HandMotion gesture) implements ServerCommand {
    public HandGesturePacket(FriendlyByteBuf buffer) {
        this(buffer.readEnum(HandMotion.class));
    }

    @Override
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
