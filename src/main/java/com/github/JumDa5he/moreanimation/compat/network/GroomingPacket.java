package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.JumDa5he.moreanimation.groom.GroomingClient;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public record GroomingPacket(UUID session, UUID player, MaidRef target, UUID chair, int phase, int revision,
                             float rotation,
                             boolean rotationBlocked, long since, float yaw, String model, Vec3 goal,
                             int validBrushTicks)
        implements InteractionSnapshot {
    public static final Type<GroomingPacket> TYPE = new Type<>(ModResources.id("grooming_packet"));
    public static final StreamCodec<FriendlyByteBuf, GroomingPacket> STREAM_CODEC =
            StreamCodec.ofMember(GroomingPacket::encode, GroomingPacket::new);

    @Override
    public Type<GroomingPacket> type() {
        return TYPE;
    }

    public GroomingPacket(FriendlyByteBuf buf) {
        this(buf.readUUID(), buf.readUUID(), new MaidRef(buf), buf.readUUID(), buf.readInt(), buf.readInt(),
                buf.readFloat(), buf.readBoolean(), buf.readLong(), buf.readFloat(), buf.readUtf(256),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readVarInt());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(session);
        buf.writeUUID(player);
        target.encode(buf);
        buf.writeUUID(chair);
        buf.writeInt(phase);
        buf.writeInt(revision);
        buf.writeFloat(rotation);
        buf.writeBoolean(rotationBlocked);
        buf.writeLong(since);
        buf.writeFloat(yaw);
        buf.writeUtf(model, 256);
        buf.writeDouble(goal.x);
        buf.writeDouble(goal.y);
        buf.writeDouble(goal.z);
        buf.writeVarInt(validBrushTicks);
    }

    public GroomingPacket ended() {
        return new GroomingPacket(session, player, target, chair, -1, revision, rotation, rotationBlocked,
                since, yaw, model, goal, validBrushTicks);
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
        GroomingClient.receive(this);
    }
}
