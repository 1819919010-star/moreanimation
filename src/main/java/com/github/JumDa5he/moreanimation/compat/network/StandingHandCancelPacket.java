package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record StandingHandCancelPacket(UUID session) implements ServerCommand {
    public static final Type<StandingHandCancelPacket> TYPE = new Type<>(ModResources.id("standing_hand_cancel"));
    public static final StreamCodec<FriendlyByteBuf, StandingHandCancelPacket> STREAM_CODEC =
            StreamCodec.ofMember(StandingHandCancelPacket::encode, StandingHandCancelPacket::new);

    @Override
    public Type<StandingHandCancelPacket> type() {
        return TYPE;
    }

    public StandingHandCancelPacket(FriendlyByteBuf buffer) {
        this(buffer.readUUID());
    }

    @Override
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUUID(session);
    }

    @Override
    public void apply(ServerPlayer player) {
        StandingHandEvent.cancelRequest(player, session);
    }
}
