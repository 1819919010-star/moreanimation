package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.hand.FlickSession;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

/** 只上报按键状态与目标。序号用来排除上一轮的松键，不能指定时长、伤害或动作。 */
public record FlickRequestPacket(MaidRef target, int sequence, Phase phase) implements ServerCommand {
    public enum Phase { PRESS, KEEP, RELEASE, CANCEL }

    public static final Type<FlickRequestPacket> TYPE = new Type<>(ModResources.id("flick_request"));
    public static final StreamCodec<FriendlyByteBuf, FlickRequestPacket> STREAM_CODEC =
            StreamCodec.ofMember(FlickRequestPacket::encode, FlickRequestPacket::new);

    @Override
    public Type<FlickRequestPacket> type() {
        return TYPE;
    }

    public FlickRequestPacket(FriendlyByteBuf buffer) {
        this(new MaidRef(buffer), buffer.readVarInt(), buffer.readEnum(Phase.class));
    }

    public void encode(FriendlyByteBuf buffer) {
        target.encode(buffer);
        buffer.writeVarInt(sequence);
        buffer.writeEnum(phase);
    }

    @Override
    public void apply(ServerPlayer player) {
        FlickSession.input(player, this);
    }
}
