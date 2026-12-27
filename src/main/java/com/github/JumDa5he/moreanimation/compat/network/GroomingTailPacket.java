package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.JumDa5he.moreanimation.groom.GroomingTails;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record GroomingTailPacket(UUID session, MaidRef target, int revision, int tail, boolean fixed, boolean dragging,
                                 float[] angles)
        implements InteractionSnapshot {
    public static final Type<GroomingTailPacket> TYPE = new Type<>(ModResources.id("grooming_tail_packet"));
    public static final StreamCodec<FriendlyByteBuf, GroomingTailPacket> STREAM_CODEC =
            StreamCodec.ofMember(GroomingTailPacket::encode, GroomingTailPacket::new);

    @Override
    public Type<GroomingTailPacket> type() {
        return TYPE;
    }

    public static final int COMPONENTS = 21;

    public GroomingTailPacket {
        if (angles.length != COMPONENTS) throw new IllegalArgumentException("尾链必须包含七节旋转");
        angles = angles.clone();
    }

    @Override
    public float[] angles() {
        return angles.clone();
    }

    public boolean samePose(GroomingTailPacket other) {
        if (other == null || fixed != other.fixed || dragging != other.dragging || tail != other.tail
                || revision != other.revision || !session.equals(other.session) || !target.equals(other.target))
            return false;
        for (int i = 0; i < COMPONENTS; i++) {
            if (quantize(angles[i]) != quantize(other.angles[i])) return false;
        }
        return true;
    }

    private static int quantize(float angle) {
        return Math.round(angle * 10000);
    }

    public GroomingTailPacket(FriendlyByteBuf buf) {
        this(buf.readUUID(), new MaidRef(buf), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), read(buf));
    }

    private static float[] read(FriendlyByteBuf buf) {
        float[] angles = new float[COMPONENTS];
        for (int i = 0; i < angles.length; i++) angles[i] = buf.readShort() / 10000f;
        return angles;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(session);
        target.encode(buf);
        buf.writeVarInt(revision);
        buf.writeVarInt(tail);
        buf.writeBoolean(fixed);
        buf.writeBoolean(dragging);
        for (float angle : angles) buf.writeShort(quantize(angle));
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
        GroomingTails.receive(this);
    }
}
