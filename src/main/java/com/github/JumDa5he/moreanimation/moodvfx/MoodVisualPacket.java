package com.github.JumDa5he.moreanimation.moodvfx;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** 仅同步效果边沿；末尾来源快照供调试，不作为另一套哭泣状态。 */
public record MoodVisualPacket(int entityId, UUID maid, ResourceLocation dimension,
                               MoodVisualState.Effect effect, MoodVisualState.Reason reason,
                               long startServerTick, int duration, long generation,
                               int questionCount, boolean sosad, boolean tears,
                               List<MoodVisualState.Snapshot> layers) {
    public static final int MAX_LAYERS = 6;

    public MoodVisualPacket {
        if (layers == null || layers.size() > MAX_LAYERS) throw new IllegalArgumentException("情绪效果层数量无效");
        EnumSet<MoodVisualState.Effect> seen = EnumSet.noneOf(MoodVisualState.Effect.class);
        for (MoodVisualState.Snapshot layer : layers) {
            if (!validLayer(layer) || !seen.add(layer.effect())) throw new IllegalArgumentException("情绪效果层无效或重复");
        }
        layers = List.copyOf(layers);
    }

    /** 保留原单效果构造入口，旧调用也进入统一的分层渲染。 */
    public MoodVisualPacket(int entityId, UUID maid, ResourceLocation dimension,
                            MoodVisualState.Effect effect, MoodVisualState.Reason reason,
                            long startServerTick, int duration, long generation,
                            int questionCount, boolean sosad, boolean tears) {
        this(entityId, maid, dimension, effect, reason, startServerTick, duration, generation,
                questionCount, sosad, tears, effect == MoodVisualState.Effect.NONE ? List.of()
                        : List.of(new MoodVisualState.Snapshot(effect, reason, startServerTick, duration, questionCount, -1)));
    }

    public MoodVisualPacket(FriendlyByteBuf buffer) {
        this(buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(),
                buffer.readEnum(MoodVisualState.Effect.class), buffer.readEnum(MoodVisualState.Reason.class),
                buffer.readLong(), buffer.readVarInt(), buffer.readLong(), buffer.readVarInt(),
                buffer.readBoolean(), buffer.readBoolean(), readLayers(buffer));
    }

    private static List<MoodVisualState.Snapshot> readLayers(FriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_LAYERS) throw new IllegalArgumentException("情绪效果层数量超限");
        List<MoodVisualState.Snapshot> layers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            layers.add(new MoodVisualState.Snapshot(buffer.readEnum(MoodVisualState.Effect.class),
                    buffer.readEnum(MoodVisualState.Reason.class), buffer.readLong(), buffer.readVarInt(),
                    buffer.readVarInt(), buffer.readLong()));
        }
        return layers;
    }

    private static boolean validLayer(MoodVisualState.Snapshot layer) {
        if (layer == null || layer.effect() == null || layer.effect() == MoodVisualState.Effect.NONE
                || layer.reason() == null || layer.reason() == MoodVisualState.Reason.NONE
                || layer.startServerTick() < 0 || layer.duration() < 0
                || layer.startServerTick() > Long.MAX_VALUE - layer.duration()
                || layer.questionCount() < 0 || layer.questionCount() > 2
                || layer.effect() == MoodVisualState.Effect.QUESTION && layer.questionCount() == 0) return false;
        return layer.fadeStartTick() == -1 || layer.duration() > 0
                && layer.fadeStartTick() >= layer.startServerTick()
                && layer.fadeStartTick() < layer.startServerTick() + (long) layer.duration();
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(entityId);
        buffer.writeUUID(maid);
        buffer.writeResourceLocation(dimension);
        buffer.writeEnum(effect);
        buffer.writeEnum(reason);
        buffer.writeLong(startServerTick);
        buffer.writeVarInt(duration);
        buffer.writeLong(generation);
        buffer.writeVarInt(questionCount);
        buffer.writeBoolean(sosad);
        buffer.writeBoolean(tears);
        buffer.writeVarInt(layers.size());
        for (MoodVisualState.Snapshot layer : layers) {
            buffer.writeEnum(layer.effect());
            buffer.writeEnum(layer.reason());
            buffer.writeLong(layer.startServerTick());
            buffer.writeVarInt(layer.duration());
            buffer.writeVarInt(layer.questionCount());
            buffer.writeLong(layer.fadeStartTick());
        }
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.github.JumDa5he.moreanimation.moodvfx.client.MoodVisualClient.accept(this)));
        context.setPacketHandled(true);
    }
}
