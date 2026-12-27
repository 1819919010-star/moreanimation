package com.github.JumDa5he.moreanimation.compat.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.UUID;

/**
 * 参与者在女仆身旁时已属于追踪者。实体卸载后仍通知操作者退出界面。
 */
public final class SessionAudience {
    private SessionAudience() {
    }

    public static void send(MaidRef target, UUID owner, CustomPacketPayload packet) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, target.dimension()));
        var maid = target.resolve(level);
        if (maid != null) {
            PacketDistributor.sendToPlayersTrackingEntity(maid, packet);
            if (!(packet instanceof InteractionSnapshot state) || state.active()) return;
        }
        var player = server.getPlayerList().getPlayer(owner);
        if (maid == null) {
            if (player != null) PacketDistributor.sendToPlayer(player, packet);
        } else {
            finishUntracked(maid, player, packet);
        }
    }

    // 平时由游戏追踪列表直接分发。只在结束时检查刚离开追踪范围的参与者，避免正常帧复制列表。
    static void finishUntracked(EntityMaid maid, ServerPlayer owner, CustomPacketPayload packet) {
        if (owner == null || !(maid.level() instanceof ServerLevel level)) return;
        if (!level.getChunkSource().chunkMap.getPlayersWatching(maid).contains(owner)) {
            PacketDistributor.sendToPlayer(owner, packet);
        }
    }
}
