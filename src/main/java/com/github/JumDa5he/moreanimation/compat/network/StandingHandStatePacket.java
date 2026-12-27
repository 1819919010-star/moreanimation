package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.StandingHandClient;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public record StandingHandStatePacket(UUID session, UUID player, MaidRef target, int phase, long since, float yaw)
        implements InteractionSnapshot {
    public StandingHandStatePacket(FriendlyByteBuf buf) {
        this(buf.readUUID(), buf.readUUID(), new MaidRef(buf), buf.readInt(), buf.readLong(), buf.readFloat());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(session);
        buf.writeUUID(player);
        target.encode(buf);
        buf.writeInt(phase);
        buf.writeLong(since);
        buf.writeFloat(yaw);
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
        return phase >= 0;
    }

    @Override
    public void update(EntityMaid maid) {
        StandingHandClient.receive(this);
    }
}
