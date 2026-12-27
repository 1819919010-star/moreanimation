package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public record FaceClickSyncPacket(MaidRef target, UUID token, FaceHitZone zone) implements InteractionSnapshot {
    public FaceClickSyncPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUUID(), buf.readEnum(FaceHitZone.class));
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUUID(token);
        buf.writeEnum(zone);
    }

    @Override
    public boolean active() {
        return true;
    }

    @Override
    public void update(EntityMaid maid) {
        FaceInteractionState.receiveClick(target.id(), zone);
    }
}
