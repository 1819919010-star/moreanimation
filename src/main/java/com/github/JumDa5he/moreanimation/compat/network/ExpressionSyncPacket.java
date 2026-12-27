package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

public record ExpressionSyncPacket(MaidRef target, String expression, String source, long start, int duration)
        implements MaidSnapshot {
    public static final Type<ExpressionSyncPacket> TYPE = new Type<>(ModResources.id("expression_sync"));
    public static final StreamCodec<FriendlyByteBuf, ExpressionSyncPacket> STREAM_CODEC =
            StreamCodec.ofMember(ExpressionSyncPacket::encode, ExpressionSyncPacket::new);

    @Override
    public Type<ExpressionSyncPacket> type() {
        return TYPE;
    }

    public ExpressionSyncPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readUtf(64), buf.readUtf(128), buf.readLong(), buf.readVarInt());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeUtf(expression, 64);
        buf.writeUtf(source, 128);
        buf.writeLong(start);
        buf.writeVarInt(duration);
    }

    @Override
    public void apply(EntityMaid maid) {
        MaidAnimationData.setExpressionLocal(maid, expression, source, start, duration);
    }
}
