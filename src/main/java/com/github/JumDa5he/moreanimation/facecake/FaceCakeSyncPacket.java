package com.github.JumDa5he.moreanimation.facecake;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.function.Supplier;

/** 只同步变化和追踪快照，客户端不会收到每刻倒计时或模型矩阵。 */
public record FaceCakeSyncPacket(int entityId, UUID maid, ResourceLocation dimension, long generation,
                                 int phase, int biteStage, int feedback) {
    public static final int SILENT = 0, ATTACH = 1, BITE = 2, BRUSH = 3;
    public FaceCakeSyncPacket(FriendlyByteBuf buffer) {
        this(buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(), buffer.readLong(),
                buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
    }
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(entityId); buffer.writeUUID(maid); buffer.writeResourceLocation(dimension);
        buffer.writeLong(generation); buffer.writeVarInt(phase); buffer.writeVarInt(biteStage); buffer.writeVarInt(feedback);
    }
    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> FaceCakeClient.accept(this)));
        context.setPacketHandled(true);
    }
}
