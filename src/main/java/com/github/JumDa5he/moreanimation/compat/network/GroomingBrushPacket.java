package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.JumDa5he.moreanimation.groom.GroomingClient;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record GroomingBrushPacket(UUID session, MaidRef target, int revision, int part, float x, float y, float z)
        implements InteractionSnapshot {
    public static final Type<GroomingBrushPacket> TYPE = new Type<>(ModResources.id("grooming_brush_packet"));
    public static final StreamCodec<FriendlyByteBuf, GroomingBrushPacket> STREAM_CODEC =
            StreamCodec.ofMember(GroomingBrushPacket::encode, GroomingBrushPacket::new);

    @Override
    public Type<GroomingBrushPacket> type() {
        return TYPE;
    }

    public GroomingBrushPacket(FriendlyByteBuf buf) {
        this(buf.readUUID(), new MaidRef(buf), buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(session);
        target.encode(buf);
        buf.writeVarInt(revision);
        buf.writeVarInt(part);
        buf.writeFloat(x);
        buf.writeFloat(y);
        buf.writeFloat(z);
    }

    public UUID maid() {
        return target.uuid();
    }

    @Override
    public UUID token() {
        return session;
    }

    @Override
    public boolean active() {
        return true;
    }

    @Override
    public void update(EntityMaid maid) {
        GroomingClient.brush(this);
    }
}
