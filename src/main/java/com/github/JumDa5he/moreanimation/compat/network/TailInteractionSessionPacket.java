package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.TailInteractionState;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record TailInteractionSessionPacket(MaidRef target, UUID token, boolean active, boolean sittingBase)
        implements InteractionSnapshot {
    public static final Type<TailInteractionSessionPacket> TYPE = new Type<>(ModResources.id("tail_interaction_session"));
    public static final StreamCodec<FriendlyByteBuf, TailInteractionSessionPacket> STREAM_CODEC =
            StreamCodec.ofMember(TailInteractionSessionPacket::encode, TailInteractionSessionPacket::new);

    @Override
    public Type<TailInteractionSessionPacket> type() {
        return TYPE;
    }

    public TailInteractionSessionPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUUID(), buf.readBoolean(), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUUID(token);
        buf.writeBoolean(active);
        buf.writeBoolean(sittingBase);
    }

    @Override
    public void update(EntityMaid maid) {
        if (active) TailInteractionState.beginConfirmed(target, token, sittingBase);
        else TailInteractionState.endConfirmed(token);
    }
}
