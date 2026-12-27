package com.github.JumDa5he.moreanimation.compat.network;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.UUID;

/**
 * 参与者在女仆身旁时已属于追踪者。实体卸载后仍通知操作者退出界面。
 */
public final class SessionAudience {
    private SessionAudience() {
    }

    public static void send(MaidRef target, UUID owner, Object packet) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, target.dimension()));
        var maid = target.resolve(level);
        if (maid != null) {
            MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid), packet);
        } else {
            var player = server.getPlayerList().getPlayer(owner);
            if (player != null) MoreAnimationNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
        }
    }
}
