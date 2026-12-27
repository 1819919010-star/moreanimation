package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record HuggingSyncPacket(int entityId, boolean hugging) implements LegacyInteractionFlag {
    private static final String TAG_HUGGING = "moreanimation_hugging";

    public static final CustomPacketPayload.Type<HuggingSyncPacket> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(MoreAnimation.MOD_ID, "hugging"));

    public static final StreamCodec<ByteBuf, HuggingSyncPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, HuggingSyncPacket::entityId,
            ByteBufCodecs.BOOL, HuggingSyncPacket::hugging,
            HuggingSyncPacket::new);

    public static void handle(HuggingSyncPacket message, IPayloadContext context) {
        LegacyInteractionFlag.receive(message, context);
    }

    @Override
    public void writeFlag(CompoundTag data) {
        data.putBoolean(TAG_HUGGING, hugging);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
