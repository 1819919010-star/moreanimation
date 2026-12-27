package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.TailInteractionState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public record TailPoseSyncPacket(MaidRef target, UUID token, boolean active, boolean sittingBase, TailPoseData pose)
        implements InteractionSnapshot {
    public TailPoseSyncPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUUID(), buf.readBoolean(), buf.readBoolean(), new TailPoseData(buf));
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUUID(token);
        buf.writeBoolean(active);
        buf.writeBoolean(sittingBase);
        pose.encode(buf);
    }

    @Override
    public void update(EntityMaid maid) {
        TailInteractionState.receiveRemotePose(target.id(), active, sittingBase, pose);
    }
}
