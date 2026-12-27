package com.github.JumDa5he.moreanimation.compat.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 请求只在服务器主线程消费，排队期间退出或重生的旧玩家不能继续控制当前会话。
 */
public interface ServerCommand {
    void encode(FriendlyByteBuf buffer);

    void apply(ServerPlayer player);

    default boolean wellFormed() {
        return true;
    }

    default void handle(Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        var sender = context.getSender();
        if (sender != null && wellFormed()) {
            context.enqueueWork(() -> {
                if (sender.server.getPlayerList().getPlayer(sender.getUUID()) == sender) apply(sender);
            });
        }
        context.setPacketHandled(true);
    }
}
