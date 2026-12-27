package com.github.JumDa5he.moreanimation.compat.network;

import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

public final class MoreAnimationNetwork {
    private MoreAnimationNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("4.3.0").executesOn(HandlerThread.MAIN);
        boolean client = FMLEnvironment.dist.isClient();
        for (var message : PacketTable.TYPES) message.register(registrar, client);
    }
}
