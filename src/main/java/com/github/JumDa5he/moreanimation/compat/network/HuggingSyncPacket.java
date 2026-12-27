package com.github.JumDa5he.moreanimation.compat.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 供旧版联动使用，参见 {@link LegacyInteractionFlag}。
 */
public class HuggingSyncPacket extends LegacyInteractionFlag {
    public HuggingSyncPacket(int entityId, boolean active) {
        super("moreanimation_hugging", entityId, active);
    }

    public HuggingSyncPacket(FriendlyByteBuf buffer) {
        this(buffer.readInt(), buffer.readBoolean());
    }

    public void encode(FriendlyByteBuf buffer) {
        encodeFlag(buffer);
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        deliverFlag(context);
    }
}
