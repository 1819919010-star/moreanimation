package com.github.JumDa5he.moreanimation.compat.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 保留旧联动的记录访问器、标签与编码。只有临时编号的兼容包不得排队、开会话或驱动动作。
 */
interface LegacyInteractionFlag extends CustomPacketPayload {
    int entityId();

    void writeFlag(CompoundTag data);

    static void receive(LegacyInteractionFlag flag, IPayloadContext context) {
        context.enqueueWork(() -> {
            var level = context.player().level();
            if (level.isClientSide && level.getEntity(flag.entityId()) instanceof EntityMaid maid && !maid.isRemoved())
                flag.writeFlag(maid.getPersistentData());
        });
    }
}
