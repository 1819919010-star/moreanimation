package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.groom.GroomingClient;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public record GroomingBrushContactSyncPacket(UUID session, MaidRef target, int revision, int tail, int part)
        implements InteractionSnapshot {
    public GroomingBrushContactSyncPacket(FriendlyByteBuf buf) {
        this(buf.readUUID(), new MaidRef(buf), buf.readVarInt(), buf.readShort(), buf.readShort());
    }

    public boolean valid() {
        return revision >= 0 && (tail == -1 && part == -1 || tail >= 0 && tail < 1024 && part >= 0 && part < 1024);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(session);
        target.encode(buf);
        buf.writeVarInt(revision);
        buf.writeShort(tail);
        buf.writeShort(part);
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
        if (valid()) GroomingClient.brushContact(this);
    }
}
