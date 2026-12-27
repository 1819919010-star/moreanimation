package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.TailPullEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

public record TailPullTriggerPacket(MaidRef target) implements MaidCommand {
    public TailPullTriggerPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf));
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid maid) {
        TailPullEvent.triggerTailPull(player, maid);
    }
}
