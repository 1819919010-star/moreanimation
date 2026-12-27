package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record StandingHandCancelPacket(UUID session) implements ServerCommand {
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
