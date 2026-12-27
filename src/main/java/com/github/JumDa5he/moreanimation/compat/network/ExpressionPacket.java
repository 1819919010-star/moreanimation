package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.TerminalActions;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

public record ExpressionPacket(MaidRef target, String action) implements MaidCommand {
    public static final Type<ExpressionPacket> TYPE = new Type<>(ModResources.id("expression"));
    public static final StreamCodec<FriendlyByteBuf, ExpressionPacket> STREAM_CODEC =
            StreamCodec.ofMember(ExpressionPacket::encode, ExpressionPacket::new);

    @Override
    public Type<ExpressionPacket> type() {
        return TYPE;
    }

    public ExpressionPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUtf(64));
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUtf(action, 64);
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid maid) {
        if (TerminalActions.allowed(player, maid))
            MaidAnimationData.setManualExpression(maid, "stop".equals(action) ? "" : action);
    }
}
