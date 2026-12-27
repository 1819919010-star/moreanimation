package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.tears.LocalTears;
import com.github.JumDa5he.moreanimation.compat.event.CryReason;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

public record CryingSyncPacket(int entityId, UUID maid, ResourceLocation dimension, String model,
                               CryReason reason, long start, long end) implements CustomPacketPayload {
    public static final Type<CryingSyncPacket> TYPE = new Type<>(ModResources.id("crying_sync"));
    public static final StreamCodec<FriendlyByteBuf, CryingSyncPacket> STREAM_CODEC =
            StreamCodec.ofMember(CryingSyncPacket::encode, CryingSyncPacket::new);

    @Override
    public Type<CryingSyncPacket> type() {
        return TYPE;
    }

    public CryingSyncPacket(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readUUID(), buf.readResourceLocation(), buf.readUtf(),
                buf.readEnum(CryReason.class), buf.readLong(), buf.readLong());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeUUID(maid);
        buf.writeResourceLocation(dimension);
        buf.writeUtf(model);
        buf.writeEnum(reason);
        buf.writeLong(start);
        buf.writeLong(end);
    }

    public static void handle(CryingSyncPacket packet, IPayloadContext context) {
        // 眼泪按模型和来源合并。LocalTears 会等待对应的形态到达，结束包也从同一处撤销。
        context.enqueueWork(() -> LocalTears.receive(packet));
    }
}
