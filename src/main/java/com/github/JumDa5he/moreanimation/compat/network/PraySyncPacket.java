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

public record PraySyncPacket(int entityId, boolean praying) implements LegacyInteractionFlag {
    private static final String TAG_PRAY = "moreanimation_pray";

    public static final CustomPacketPayload.Type<PraySyncPacket> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(MoreAnimation.MOD_ID, "pray"));

    public static final StreamCodec<ByteBuf, PraySyncPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, PraySyncPacket::entityId,
            ByteBufCodecs.BOOL, PraySyncPacket::praying,
            PraySyncPacket::new);

    public static void handle(PraySyncPacket message, IPayloadContext context) {
        LegacyInteractionFlag.receive(message, context);
    }

    @Override
    public void writeFlag(CompoundTag data) {
        data.putBoolean(TAG_PRAY, praying);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
