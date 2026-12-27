package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.ClientMaidInbox;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 实体首次进入视野时，保留先于生成包到达的状态及其到达顺序。
 */
public interface MaidSnapshot extends CustomPacketPayload {
    MaidRef target();

    void apply(EntityMaid maid);

    static void receive(MaidSnapshot packet, IPayloadContext context) {
        ClientMaidInbox.accept(packet.target(), packet::apply);
    }
}
