package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.TailDragInteractionEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record TailInteractionRequestPacket(MaidRef target, UUID closing) implements MaidCommand {
    public TailInteractionRequestPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readNullable(FriendlyByteBuf::readUUID));
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeNullable(closing, FriendlyByteBuf::writeUUID);
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid maid) {
        if (closing != null) TailDragInteractionEvent.stopIfCurrent(player, maid, closing);
        else TailDragInteractionEvent.begin(player, maid);
    }
}
