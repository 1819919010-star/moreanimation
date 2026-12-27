package com.github.JumDa5he.moreanimation.compat.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 所有上行消息由 NeoForge 在主线程分发，换人或重生后的旧连接不再有控制权。
 */
public interface ServerCommand extends CustomPacketPayload {
    void encode(FriendlyByteBuf buffer);

    void apply(ServerPlayer player);

    default boolean wellFormed() {
        return true;
    }

    static void dispatch(ServerCommand input, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer sender && input.wellFormed()
                && !sender.isRemoved() && sender.getServer() != null
                && sender.getServer().getPlayerList().getPlayer(sender.getUUID()) == sender) {
            input.apply(sender);
        }
    }
}
