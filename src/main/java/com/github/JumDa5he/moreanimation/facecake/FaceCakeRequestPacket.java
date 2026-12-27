package com.github.JumDa5he.moreanimation.facecake;

import com.github.JumDa5he.moreanimation.compat.network.MaidCommand;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

public record FaceCakeRequestPacket(MaidRef target) implements MaidCommand {
    public static final Type<FaceCakeRequestPacket> TYPE = new Type<>(ModResources.id("face_cake_request"));
    public static final StreamCodec<FriendlyByteBuf, FaceCakeRequestPacket> STREAM_CODEC =
            StreamCodec.ofMember(FaceCakeRequestPacket::encode, FaceCakeRequestPacket::new);

    @Override
    public Type<FaceCakeRequestPacket> type() {
        return TYPE;
    }

    public FaceCakeRequestPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf));
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid maid) {
        FaceCakeServer.request(player, maid.getId());
    }
}
