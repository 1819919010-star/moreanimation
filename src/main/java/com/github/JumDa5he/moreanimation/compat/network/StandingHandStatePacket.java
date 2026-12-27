package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.StandingHandClient;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record StandingHandStatePacket(UUID session, UUID player, MaidRef target, int phase, long since, float yaw)
        implements InteractionSnapshot {
    public static final Type<StandingHandStatePacket> TYPE = new Type<>(ModResources.id("standing_hand_state"));
    public static final StreamCodec<FriendlyByteBuf, StandingHandStatePacket> STREAM_CODEC =
            StreamCodec.ofMember(StandingHandStatePacket::encode, StandingHandStatePacket::new);

    @Override
    public Type<StandingHandStatePacket> type() {
        return TYPE;
    }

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
