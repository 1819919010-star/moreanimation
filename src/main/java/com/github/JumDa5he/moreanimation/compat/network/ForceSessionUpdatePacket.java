package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public record ForceSessionUpdatePacket(UUID sessionId, int sequence, Vec3 anchorOffset,
                                       int reachSteps) implements ServerCommand {
    public static final Type<ForceSessionUpdatePacket> TYPE = new Type<>(ModResources.id("force_session_update_packet"));
    public static final StreamCodec<FriendlyByteBuf, ForceSessionUpdatePacket> STREAM_CODEC =
            StreamCodec.ofMember(ForceSessionUpdatePacket::encode, ForceSessionUpdatePacket::new);

    @Override
    public Type<ForceSessionUpdatePacket> type() {
        return TYPE;
    }

    public ForceSessionUpdatePacket(UUID sessionId, int sequence, Vec3 anchorOffset) {
        this(sessionId, sequence, anchorOffset, 0);
    }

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
