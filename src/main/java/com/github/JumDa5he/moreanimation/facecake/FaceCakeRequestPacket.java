package com.github.JumDa5he.moreanimation.facecake;

import com.github.JumDa5he.moreanimation.compat.network.MaidCommand;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

public record FaceCakeRequestPacket(MaidRef target) implements MaidCommand {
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
