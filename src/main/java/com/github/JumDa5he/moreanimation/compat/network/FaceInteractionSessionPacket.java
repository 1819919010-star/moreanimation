package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public record FaceInteractionSessionPacket(MaidRef target, UUID token, boolean active)
        implements InteractionSnapshot {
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
