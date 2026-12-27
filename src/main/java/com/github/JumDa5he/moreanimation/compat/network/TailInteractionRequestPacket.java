package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.TailDragInteractionEvent;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record TailInteractionRequestPacket(MaidRef target, UUID closing) implements MaidCommand {
    public static final Type<TailInteractionRequestPacket> TYPE = new Type<>(ModResources.id("tail_interaction_request"));
    public static final StreamCodec<FriendlyByteBuf, TailInteractionRequestPacket> STREAM_CODEC =
            StreamCodec.ofMember(TailInteractionRequestPacket::encode, TailInteractionRequestPacket::new);

    @Override
    public Type<TailInteractionRequestPacket> type() {
        return TYPE;
    }

    public TailInteractionRequestPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readNullable(b -> b.readUUID()));
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeNullable(closing, (b, id) -> b.writeUUID(id));
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid maid) {
        if (closing != null) TailDragInteractionEvent.stopIfCurrent(player, maid, closing);
        else TailDragInteractionEvent.begin(player, maid);
    }
}
