package com.github.JumDa5he.moreanimation.compat.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 兼容早期联动写入的客户端标签。仅保留原构造方法、编号与字节布局。
 * 此格式只有临时实体编号，只能立即投递，不能排队重试、申请会话或启动动作。
 */
abstract class LegacyInteractionFlag {
    private final String tag;
    private final int entityId;
    private final boolean active;

    LegacyInteractionFlag(String tag, int entityId, boolean active) {
        this.tag = tag;
        this.entityId = entityId;
        this.active = active;
    }

    final void encodeFlag(FriendlyByteBuf buffer) {
        buffer.writeInt(entityId);
        buffer.writeBoolean(active);
    }

    final void deliverFlag(Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::deliver));
        context.setPacketHandled(true);
    }

    private void deliver() {
        var world = Minecraft.getInstance().level;
        if (world != null && world.getEntity(entityId) instanceof EntityMaid maid) apply(maid);
    }

    void apply(EntityMaid maid) {
        maid.getPersistentData().putBoolean(tag, active);
    }
}
