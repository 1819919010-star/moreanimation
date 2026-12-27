package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget.Span;
import com.github.JumDa5he.moreanimation.collision.ForcePressCapture;
import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

public record ForceSessionBeginPacket(boolean capture, ActivePushPullRequestPacket request,
                                      Span span) implements ServerCommand {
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
