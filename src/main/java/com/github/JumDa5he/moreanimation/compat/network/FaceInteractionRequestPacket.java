package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record FaceInteractionRequestPacket(MaidRef target, UUID closing, boolean ysmCamera) implements MaidCommand {
    public static final Type<FaceInteractionRequestPacket> TYPE = new Type<>(ModResources.id("face_interaction_request"));
    public static final StreamCodec<FriendlyByteBuf, FaceInteractionRequestPacket> STREAM_CODEC =
            StreamCodec.ofMember(FaceInteractionRequestPacket::encode, FaceInteractionRequestPacket::new);

    @Override
    public Type<FaceInteractionRequestPacket> type() {
        return TYPE;
    }

    public FaceInteractionRequestPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readNullable(b -> b.readUUID()), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeNullable(closing, (b, id) -> b.writeUUID(id));
        buf.writeBoolean(ysmCamera);
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid maid) {
        if (closing != null) FaceInteractionEvent.stopIfCurrent(player, maid, closing);
        else FaceInteractionEvent.begin(player, maid, ysmCamera);
    }
}
