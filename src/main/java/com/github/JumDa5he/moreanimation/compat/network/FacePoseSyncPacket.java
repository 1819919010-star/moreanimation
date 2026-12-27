package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record FacePoseSyncPacket(MaidRef target, UUID token, boolean active,
                                 FacePoseData pose) implements InteractionSnapshot {
    public static final Type<FacePoseSyncPacket> TYPE = new Type<>(ModResources.id("face_pose_sync"));
    public static final StreamCodec<FriendlyByteBuf, FacePoseSyncPacket> STREAM_CODEC =
            StreamCodec.ofMember(FacePoseSyncPacket::encode, FacePoseSyncPacket::new);

    @Override
    public Type<FacePoseSyncPacket> type() {
        return TYPE;
    }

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
