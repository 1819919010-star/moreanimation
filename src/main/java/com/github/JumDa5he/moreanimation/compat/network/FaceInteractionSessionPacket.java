package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record FaceInteractionSessionPacket(MaidRef target, UUID token, boolean active)
        implements InteractionSnapshot {
    public static final Type<FaceInteractionSessionPacket> TYPE = new Type<>(ModResources.id("face_interaction_session"));
    public static final StreamCodec<FriendlyByteBuf, FaceInteractionSessionPacket> STREAM_CODEC =
            StreamCodec.ofMember(FaceInteractionSessionPacket::encode, FaceInteractionSessionPacket::new);

    @Override
    public Type<FaceInteractionSessionPacket> type() {
        return TYPE;
    }

    public FaceInteractionSessionPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUUID(), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUUID(token);
        buf.writeBoolean(active);
    }

    @Override
    public void update(EntityMaid maid) {
        if (active) FaceInteractionState.beginConfirmed(target, token);
        else FaceInteractionState.endConfirmed(token);
    }
}
