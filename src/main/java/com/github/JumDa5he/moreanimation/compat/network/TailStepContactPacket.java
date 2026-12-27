package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.TailStepEvent;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** 只在压实或主动抬脚时发送。落点仅用于腿部绘制和脱离判定，不移动实体。 */
public record TailStepContactPacket(UUID token, boolean release, Vec3 offset) implements ServerCommand {
    public static final Type<TailStepContactPacket> TYPE = new Type<>(ModResources.id("tail_step_contact"));
    public static final StreamCodec<FriendlyByteBuf, TailStepContactPacket> STREAM_CODEC =
            StreamCodec.ofMember(TailStepContactPacket::encode, TailStepContactPacket::new);

    @Override
    public Type<TailStepContactPacket> type() {
        return TYPE;
    }

    public TailStepContactPacket(FriendlyByteBuf buf) {
        this(buf.readUUID(), buf.readBoolean(), ForceSessionSyncPacket.vector(buf));
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(token);
        buf.writeBoolean(release);
        ForceSessionSyncPacket.vector(buf, offset);
    }

    public void apply(ServerPlayer player) {
        TailStepEvent.contact(player, token, release, offset);
    }
}
