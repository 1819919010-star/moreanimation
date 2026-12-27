package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public record FacePoseSyncPacket(MaidRef target, UUID token, boolean active,
                                 FacePoseData pose) implements InteractionSnapshot {
    public FacePoseSyncPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUUID(), buf.readBoolean(), FacePoseData.read(buf));
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUUID(token);
        buf.writeBoolean(active);
        pose.write(buf);
    }

    @Override
    public void update(EntityMaid maid) {
        FaceInteractionState.receiveRemotePose(target.id(), active, pose);
    }
}
