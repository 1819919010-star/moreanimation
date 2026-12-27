package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.TerminalActions;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

public record TerminalControlPacket(MaidRef target, String command, String category, String value, boolean enabled)
        implements MaidCommand {
    public static final Type<TerminalControlPacket> TYPE = new Type<>(ModResources.id("terminal_control"));
    public static final StreamCodec<FriendlyByteBuf, TerminalControlPacket> STREAM_CODEC =
            StreamCodec.ofMember(TerminalControlPacket::encode, TerminalControlPacket::new);

    @Override
    public Type<TerminalControlPacket> type() {
        return TYPE;
    }

    public TerminalControlPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUtf(32), buf.readUtf(32), buf.readUtf(64), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUtf(command, 32);
        buf.writeUtf(category, 32);
        buf.writeUtf(value, 64);
        buf.writeBoolean(enabled);
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid maid) {
        TerminalActions.apply(player, maid, command, category, value, enabled);
    }
}
