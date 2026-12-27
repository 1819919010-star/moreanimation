package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.EarPullEvent;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record EarPullTriggerPacket(MaidRef target, UUID gesture, int mode, int side) implements MaidCommand {
    public static final Type<EarPullTriggerPacket> TYPE = new Type<>(ModResources.id("earpull_trigger"));
    public static final StreamCodec<FriendlyByteBuf, EarPullTriggerPacket> STREAM_CODEC =
            StreamCodec.ofMember(EarPullTriggerPacket::encode, EarPullTriggerPacket::new);

    @Override
    public Type<EarPullTriggerPacket> type() {
        return TYPE;
    }

    public static final int MODE_START = 0, MODE_END = 1, MODE_KEEP = 2;

    public EarPullTriggerPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUUID(), buf.readByte(), buf.readByte());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUUID(gesture);
        buf.writeByte(mode);
        buf.writeByte(side);
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid maid) {
        switch (mode) {
            case MODE_START -> EarPullEvent.begin(player, maid, gesture, side);
            case MODE_KEEP -> EarPullEvent.keep(player, maid, gesture);
            case MODE_END -> EarPullEvent.end(player, maid, gesture);
        }
    }
}
