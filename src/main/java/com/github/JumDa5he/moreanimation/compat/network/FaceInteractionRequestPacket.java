package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record FaceInteractionRequestPacket(MaidRef target, UUID closing, boolean ysmCamera) implements MaidCommand {
    public FaceInteractionRequestPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readNullable(FriendlyByteBuf::readUUID), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeNullable(closing, FriendlyByteBuf::writeUUID);
        buf.writeBoolean(ysmCamera);
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid maid) {
        if (closing != null) FaceInteractionEvent.stopIfCurrent(player, maid, closing);
        else FaceInteractionEvent.begin(player, maid, ysmCamera);
    }
}
