package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public record SlapFeedbackPacket(MaidRef target, UUID token) implements InteractionSnapshot {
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
