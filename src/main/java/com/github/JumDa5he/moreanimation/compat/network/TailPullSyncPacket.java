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

public record TailPullSyncPacket(int entityId, boolean pulling) implements LegacyInteractionFlag {
    private static final String TAG_TAILPULL = "moreanimation_tailpull";

    public static final CustomPacketPayload.Type<TailPullSyncPacket> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(MoreAnimation.MOD_ID, "tailpull"));

    public static final StreamCodec<ByteBuf, TailPullSyncPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, TailPullSyncPacket::entityId,
            ByteBufCodecs.BOOL, TailPullSyncPacket::pulling,
            TailPullSyncPacket::new);

    public static void handle(TailPullSyncPacket message, IPayloadContext context) {
        LegacyInteractionFlag.receive(message, context);
    }

    @Override
    public void writeFlag(CompoundTag data) {
        data.putBoolean(TAG_TAILPULL, pulling);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
