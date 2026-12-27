package com.github.JumDa5he.moreanimation.moodvfx;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/** 仅同步效果边沿；末尾来源快照供调试，不作为另一套哭泣状态。 */
public record MoodVisualPacket(int entityId, UUID maid, ResourceLocation dimension,
                               MoodVisualState.Effect effect, MoodVisualState.Reason reason,
                               long startServerTick, int duration, long generation,
                               int questionCount, boolean sosad, boolean tears,
                               List<MoodVisualState.Snapshot> layers) implements CustomPacketPayload {
    public static final int MAX_LAYERS = 6;
    public static final Type<MoodVisualPacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("moreanimation", "mood_visual"));
    public static final StreamCodec<FriendlyByteBuf, MoodVisualPacket> STREAM_CODEC = new StreamCodec<>() {
        @Override public MoodVisualPacket decode(FriendlyByteBuf buffer) { return new MoodVisualPacket(buffer); }
        @Override public void encode(FriendlyByteBuf buffer, MoodVisualPacket value) { value.encode(buffer); }
    };

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public MoodVisualPacket {
        if (maid == null || dimension == null || generation < 0 || effect == null || reason == null
                || startServerTick < 0 || duration < 0 || startServerTick > Long.MAX_VALUE - duration
                || questionCount < 0 || questionCount > 2 || !validReason(effect, reason)
                || effect == MoodVisualState.Effect.QUESTION && questionCount == 0
                || effect != MoodVisualState.Effect.QUESTION && questionCount != 0
                || effect == MoodVisualState.Effect.NONE && duration != 0)
            throw new IllegalArgumentException("情绪效果头信息无效");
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
                || layer.reason() == null || !validReason(layer.effect(), layer.reason())
                || layer.startServerTick() < 0 || layer.duration() < 0
                || layer.startServerTick() > Long.MAX_VALUE - layer.duration()
                || layer.questionCount() < 0 || layer.questionCount() > 2
                || layer.effect() == MoodVisualState.Effect.QUESTION && layer.questionCount() == 0
                || layer.effect() != MoodVisualState.Effect.QUESTION && layer.questionCount() != 0) return false;
        return layer.fadeStartTick() == -1 || layer.duration() > 0
                && layer.fadeStartTick() >= layer.startServerTick()
                && layer.fadeStartTick() < layer.startServerTick() + (long) layer.duration();
    }

    private static boolean validReason(MoodVisualState.Effect effect, MoodVisualState.Reason reason) {
        return switch (effect) {
            case NONE -> reason == MoodVisualState.Reason.NONE;
            case SAD_RAIN_CLOUD -> reason == MoodVisualState.Reason.SAD_REQUIRED || reason == MoodVisualState.Reason.MANUAL;
            case SUNNY_RAINBOW -> reason == MoodVisualState.Reason.CLEAR_AFTER_SAD || reason == MoodVisualState.Reason.RANDOM_IDLE
                    || reason == MoodVisualState.Reason.MANUAL || reason == MoodVisualState.Reason.WAKE_DAILY
                    || reason == MoodVisualState.Reason.MAID_EAT || reason == MoodVisualState.Reason.HEAD_PAT
                    || reason == MoodVisualState.Reason.AUTO_BLANKET;
            case QUESTION -> reason == MoodVisualState.Reason.RANDOM_IDLE || reason == MoodVisualState.Reason.MANUAL
                    || reason == MoodVisualState.Reason.OWNER_BLACKLIST || reason == MoodVisualState.Reason.HAND_PUSH
                    || reason == MoodVisualState.Reason.OWNER_FINISHED_EATING;
            case EXCLAMATION -> reason == MoodVisualState.Reason.MANUAL || reason == MoodVisualState.Reason.OWNER_CAKE
                    || reason == MoodVisualState.Reason.MANUAL_BLANKET || reason == MoodVisualState.Reason.OWNER_FINISHED_EATING
                    || reason == MoodVisualState.Reason.EXPRESSION_STARTED;
            case ANGER -> reason == MoodVisualState.Reason.MANUAL || reason == MoodVisualState.Reason.EXPRESSION_STARTED
                    || reason == MoodVisualState.Reason.VERYANGRY_EXPRESSION || reason == MoodVisualState.Reason.OWNER_ATTACK_COUNTER;
            case SPEECHLESS -> reason == MoodVisualState.Reason.MANUAL || reason == MoodVisualState.Reason.EXPRESSION_STARTED
                    || reason == MoodVisualState.Reason.WUYU_EXPRESSION;
        };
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

    public static void handle(MoodVisualPacket value, IPayloadContext context) {
        context.enqueueWork(() -> com.github.JumDa5he.moreanimation.moodvfx.client.MoodVisualClient.accept(value));
    }
}
