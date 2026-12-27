package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record FaceClickSyncPacket(MaidRef target, UUID token, FaceHitZone zone) implements InteractionSnapshot {
    public static final Type<FaceClickSyncPacket> TYPE = new Type<>(ModResources.id("face_click_sync"));
    public static final StreamCodec<FriendlyByteBuf, FaceClickSyncPacket> STREAM_CODEC =
            StreamCodec.ofMember(FaceClickSyncPacket::encode, FaceClickSyncPacket::new);

    @Override
    public Type<FaceClickSyncPacket> type() {
        return TYPE;
    }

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
