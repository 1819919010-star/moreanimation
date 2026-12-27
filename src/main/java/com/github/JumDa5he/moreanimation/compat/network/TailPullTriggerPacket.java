package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.TailPullEvent;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

public record TailPullTriggerPacket(MaidRef target) implements MaidCommand {
    public static final Type<TailPullTriggerPacket> TYPE = new Type<>(ModResources.id("tailpull_trigger"));
    public static final StreamCodec<FriendlyByteBuf, TailPullTriggerPacket> STREAM_CODEC =
            StreamCodec.ofMember(TailPullTriggerPacket::encode, TailPullTriggerPacket::new);

    @Override
    public Type<TailPullTriggerPacket> type() {
        return TYPE;
    }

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
