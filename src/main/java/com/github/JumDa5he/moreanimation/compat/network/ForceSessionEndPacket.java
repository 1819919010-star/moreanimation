package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record ForceSessionEndPacket(UUID sessionId, long requestId, boolean manualRelease, float turnLimit,
                                    float continuousLimit) implements ServerCommand {
    public static final Type<ForceSessionEndPacket> TYPE = new Type<>(ModResources.id("force_session_end_packet"));
    public static final StreamCodec<FriendlyByteBuf, ForceSessionEndPacket> STREAM_CODEC =
            StreamCodec.ofMember(ForceSessionEndPacket::encode, ForceSessionEndPacket::new);

    @Override
    public Type<ForceSessionEndPacket> type() {
        return TYPE;
    }

    public ForceSessionEndPacket(UUID sessionId, long requestId, boolean manualRelease, float turnLimit) {
        this(sessionId, requestId, manualRelease, turnLimit, 0);
    }

    public ForceSessionEndPacket(UUID sessionId, long requestId, boolean manualRelease) {
        this(sessionId, requestId, manualRelease, manualRelease ? 32 : 0);
    }

    public ForceSessionEndPacket(UUID sessionId) {
        this(sessionId, 0, false);
    }

    public ForceSessionEndPacket(long requestId) {
        this(null, requestId, false);
    }

    public ForceSessionEndPacket(UUID sessionId, long requestId) {
        this(sessionId, requestId, false);
    }

    public ForceSessionEndPacket(FriendlyByteBuf buf) {
        this(buf.readBoolean() ? buf.readUUID() : null, buf.readVarLong(), buf.readBoolean(), buf.readFloat(), buf.readFloat());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(sessionId != null);
        if (sessionId != null) buf.writeUUID(sessionId);
        buf.writeVarLong(requestId);
        buf.writeBoolean(manualRelease);
        buf.writeFloat(turnLimit);
        buf.writeFloat(continuousLimit);
    }

    @Override
    public void apply(ServerPlayer player) {
        if (sessionId != null) SustainedForceSessions.end(player, sessionId, manualRelease, turnLimit, continuousLimit);
        else if (requestId > 0) SustainedForceSessions.endPending(player, requestId);
    }
}
