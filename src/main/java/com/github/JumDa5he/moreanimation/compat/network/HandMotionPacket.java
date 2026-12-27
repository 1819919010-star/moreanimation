package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.github.JumDa5he.moreanimation.hand.client.HandClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/** 只在换动作、松键、收手和新玩家开始追踪时发送。 */
public record HandMotionPacket(UUID player, HandMotion motion, InteractionHand hand,
                               long start, int heldTicks, int duration) {
    public HandMotionPacket(FriendlyByteBuf buffer) {
        this(buffer.readUUID(), buffer.readEnum(HandMotion.class), buffer.readEnum(InteractionHand.class),
                buffer.readVarLong(),
                buffer.readVarInt(), buffer.readVarInt());
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUUID(player);
        buffer.writeEnum(motion);
        buffer.writeEnum(hand);
        buffer.writeVarLong(start);
        buffer.writeVarInt(heldTicks);
        buffer.writeVarInt(duration);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> HandClient.receive(this));
        context.setPacketHandled(true);
    }
}
