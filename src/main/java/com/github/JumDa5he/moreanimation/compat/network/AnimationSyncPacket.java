package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.animation.BodyPlayback;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/**
 * 开始、结束及新观察者共用一个服务端时间轴，不根据收包时刻重设起点。
 */
public record AnimationSyncPacket(MaidRef target, BodyPlayback.Frame frame) implements MaidSnapshot {
    public static final Type<AnimationSyncPacket> TYPE = new Type<>(ModResources.id("animation_sync"));
    public static final StreamCodec<FriendlyByteBuf, AnimationSyncPacket> STREAM_CODEC =
            StreamCodec.ofMember(AnimationSyncPacket::encode, AnimationSyncPacket::new);

    @Override
    public Type<AnimationSyncPacket> type() {
        return TYPE;
    }

    public AnimationSyncPacket(EntityMaid maid) {
        this(new MaidRef(maid), BodyPlayback.current(maid));
    }

    public AnimationSyncPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readBoolean() ? new BodyPlayback.Frame(buf.readUtf(128), buf.readLong(),
                buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readEnum(BodyPlayback.Origin.class),
                buf.readNullable(b -> b.readUUID())) : null);
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeBoolean(frame != null);
        if (frame == null) return;
        buf.writeUtf(frame.action(), 128);
        buf.writeLong(frame.start());
        buf.writeVarInt(frame.duration());
        buf.writeVarInt(frame.priority());
        buf.writeBoolean(frame.lock());
        buf.writeEnum(frame.origin());
        buf.writeNullable(frame.session(), (b, id) -> b.writeUUID(id));
    }

    @Override
    public void apply(EntityMaid maid) {
        if (frame == null) BodyPlayback.clear(maid);
        else BodyPlayback.receive(maid, frame);
    }
}
