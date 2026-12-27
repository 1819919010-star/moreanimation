package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public record ForceSessionUpdatePacket(UUID sessionId, int sequence, Vec3 anchorOffset,
                                       int reachSteps) implements ServerCommand {
    public ForceSessionUpdatePacket(FriendlyByteBuf buf) {
        this(buf.readUUID(), buf.readVarInt(), ForceSessionSyncPacket.vector(buf), buf.readByte());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(sessionId);
        buf.writeVarInt(sequence);
        ForceSessionSyncPacket.vector(buf, anchorOffset);
        buf.writeByte(reachSteps);
    }

    @Override
    public void apply(ServerPlayer player) {
        SustainedForceSessions.update(player, sessionId, sequence, anchorOffset, reachSteps);
    }
}
