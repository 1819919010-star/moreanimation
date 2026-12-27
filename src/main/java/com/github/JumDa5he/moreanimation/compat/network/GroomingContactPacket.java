package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * 有界接触样本，不包含伤害量、奖励量或任意目标实体。
 */
public record GroomingContactPacket(UUID session, int revision, int sequence, int stroke, int part, int tail,
                                    boolean active, float from, float to, float x, float y,
                                    float z) implements ServerCommand {
    public static final Type<GroomingContactPacket> TYPE = new Type<>(ModResources.id("grooming_contact"));
    public static final StreamCodec<FriendlyByteBuf, GroomingContactPacket> STREAM_CODEC =
            StreamCodec.ofMember(GroomingContactPacket::encode, GroomingContactPacket::new);

    @Override
    public Type<GroomingContactPacket> type() {
        return TYPE;
    }

    public GroomingContactPacket(FriendlyByteBuf b) {
        this(b.readUUID(), b.readInt(), b.readInt(), b.readInt(), b.readInt(), b.readInt(), b.readBoolean(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat());
    }

    public void encode(FriendlyByteBuf b) {
        b.writeUUID(session);
        b.writeInt(revision);
        b.writeInt(sequence);
        b.writeInt(stroke);
        b.writeInt(part);
        b.writeInt(tail);
        b.writeBoolean(active);
        b.writeFloat(from);
        b.writeFloat(to);
        b.writeFloat(x);
        b.writeFloat(y);
        b.writeFloat(z);
    }

    @Override
    public void apply(ServerPlayer player) {
        GroomingSession.contact(player, this);
    }
}
