package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.TailInteractionState;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record TailPoseSyncPacket(MaidRef target, UUID token, boolean active, boolean sittingBase, TailPoseData pose)
        implements InteractionSnapshot {
    public static final Type<TailPoseSyncPacket> TYPE = new Type<>(ModResources.id("tail_pose_sync"));
    public static final StreamCodec<FriendlyByteBuf, TailPoseSyncPacket> STREAM_CODEC =
            StreamCodec.ofMember(TailPoseSyncPacket::encode, TailPoseSyncPacket::new);

    @Override
    public Type<TailPoseSyncPacket> type() {
        return TYPE;
    }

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
