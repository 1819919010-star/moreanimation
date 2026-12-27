package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget.Span;
import com.github.JumDa5he.moreanimation.collision.ForcePressCapture;
import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

public record ForceSessionBeginPacket(boolean capture, ActivePushPullRequestPacket request,
                                      Span span) implements ServerCommand {
    public static final Type<ForceSessionBeginPacket> TYPE = new Type<>(ModResources.id("force_session_begin_packet"));
    public static final StreamCodec<FriendlyByteBuf, ForceSessionBeginPacket> STREAM_CODEC =
            StreamCodec.ofMember(ForceSessionBeginPacket::encode, ForceSessionBeginPacket::new);

    @Override
    public Type<ForceSessionBeginPacket> type() {
        return TYPE;
    }

    public ForceSessionBeginPacket(boolean capture, ActivePushPullRequestPacket request) {
        this(capture, request, Span.NONE);
    }

    public ForceSessionBeginPacket(FriendlyByteBuf buf) {
        this(buf.readBoolean(), new ActivePushPullRequestPacket(buf),
                buf.readBoolean() ? new Span(ForceSessionSyncPacket.vector(buf), buf.readFloat()) : Span.NONE);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(capture);
        request.encode(buf);
        buf.writeBoolean(span.length() > 0);
        if (span.length() > 0) {
            ForceSessionSyncPacket.vector(buf, span.base());
            buf.writeFloat(span.length());
        }
    }

    @Override
    public boolean wellFormed() {
        return request.wellFormed();
    }

    @Override
    public void apply(ServerPlayer player) {
        if (capture) {
            ForcePressCapture.capture(player, request.sequence(), request.targetId(), request.targetUuid(), request.pull(), request.claim());
        } else {
            SustainedForceSessions.begin(player, request.sequence(), request.targetId(), request.targetUuid(), request.pull(), request.claim(), span);
        }
    }
}
