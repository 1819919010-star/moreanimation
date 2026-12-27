package com.github.JumDa5he.moreanimation.facecake;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

public record FaceCakeSyncPacket(int entityId, UUID maid, ResourceLocation dimension, long generation,
                                 int phase, int biteStage, int feedback) implements CustomPacketPayload {
    public static final int SILENT = 0, ATTACH = 1, BITE = 2, BRUSH = 3;
    public static final Type<FaceCakeSyncPacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MoreAnimation.MOD_ID, "face_cake_sync"));
    public static final StreamCodec<FriendlyByteBuf, FaceCakeSyncPacket> STREAM_CODEC = new StreamCodec<>() {
        @Override public FaceCakeSyncPacket decode(FriendlyByteBuf buffer) {
            return new FaceCakeSyncPacket(buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(),
                    buffer.readLong(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
        }
        @Override public void encode(FriendlyByteBuf buffer, FaceCakeSyncPacket value) {
            buffer.writeVarInt(value.entityId());
            buffer.writeUUID(value.maid());
            buffer.writeResourceLocation(value.dimension());
            buffer.writeLong(value.generation());
            buffer.writeVarInt(value.phase());
            buffer.writeVarInt(value.biteStage());
            buffer.writeVarInt(value.feedback());
        }
    };
    // 接收器仅由客户端初始化注册，独立服务端不会解析客户端渲染类。
    private static volatile Consumer<FaceCakeSyncPacket> clientReceiver = ignored -> {};
    public static void setClientReceiver(Consumer<FaceCakeSyncPacket> receiver) { clientReceiver = Objects.requireNonNull(receiver); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(FaceCakeSyncPacket value, IPayloadContext context) {
        context.enqueueWork(() -> clientReceiver.accept(value));
    }
}
