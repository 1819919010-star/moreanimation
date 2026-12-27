package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public class MoreAnimationNetwork {
    private static final String PROTOCOL_VERSION = "50";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ModResources.id("anim"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    public static void init() {
        for (var packet : PacketTable.TYPES) packet.register(CHANNEL);
    }
}
