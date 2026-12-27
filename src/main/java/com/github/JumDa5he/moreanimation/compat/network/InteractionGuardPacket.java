package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;

import java.util.UUID;

public record InteractionGuardPacket(MaidRef target, UUID token, InteractionAnimationGuard.Kind kind, boolean active)
        implements MaidSnapshot {
    public static final Type<InteractionGuardPacket> TYPE = new Type<>(ModResources.id("interaction_guard"));
    public static final StreamCodec<FriendlyByteBuf, InteractionGuardPacket> STREAM_CODEC =
            StreamCodec.ofMember(InteractionGuardPacket::encode, InteractionGuardPacket::new);

    @Override
    public Type<InteractionGuardPacket> type() {
        return TYPE;
    }

    public InteractionGuardPacket(EntityMaid maid, InteractionAnimationGuard.Lease lease, boolean active) {
        this(new MaidRef(maid), lease.token(), lease.kind(), active);
    }

    public InteractionGuardPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUUID(), buf.readEnum(InteractionAnimationGuard.Kind.class), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUUID(token);
        buf.writeEnum(kind);
        buf.writeBoolean(active);
    }

    @Override
    public void apply(EntityMaid maid) {
        var dimension = ResourceKey.create(Registries.DIMENSION, target.dimension());
        InteractionAnimationGuard.receive(maid.getUUID(), new InteractionAnimationGuard.Lease(token, dimension, kind), active);
    }
}
