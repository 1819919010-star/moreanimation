package com.github.JumDa5he.moreanimation.compat.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;

/**
 * 服务端入口统一解析目标，具体玩法在主线程核对所有权、距离、物品和阶段。
 */
public interface MaidCommand extends ServerCommand {
    MaidRef target();

    void apply(ServerPlayer player, EntityMaid maid);

    @Override
    default void apply(ServerPlayer player) {
        EntityMaid maid = target().resolve(player.serverLevel());
        if (maid != null) apply(player, maid);
    }
}
