package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.ClientMaidInbox;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public interface MaidSnapshot {
    MaidRef target();

    void apply(EntityMaid maid);

    default void handle(Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> ClientMaidInbox.accept(target(), this::apply));
        context.setPacketHandled(true);
    }
}
