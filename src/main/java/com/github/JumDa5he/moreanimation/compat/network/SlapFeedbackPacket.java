package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record SlapFeedbackPacket(MaidRef target, UUID token) implements InteractionSnapshot {
    public static final Type<SlapFeedbackPacket> TYPE = new Type<>(ModResources.id("slap_feedback"));
    public static final StreamCodec<FriendlyByteBuf, SlapFeedbackPacket> STREAM_CODEC =
            StreamCodec.ofMember(SlapFeedbackPacket::encode, SlapFeedbackPacket::new);

    @Override
    public Type<SlapFeedbackPacket> type() {
        return TYPE;
    }

    public SlapFeedbackPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUUID());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUUID(token);
    }

    @Override
    public boolean active() {
        return true;
    }

    @Override
    public void update(EntityMaid maid) {
        FaceInteractionState.receiveSlap(target.id());
    }
}
