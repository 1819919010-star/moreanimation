package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.github.JumDa5he.moreanimation.hand.client.HandClient;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.InteractionHand;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** 只在换动作、松键、收手和新玩家开始追踪时发送。 */
public record HandMotionPacket(UUID player, HandMotion motion, InteractionHand hand,
                               long start, int heldTicks, int duration) implements CustomPacketPayload {
    public static final Type<HandMotionPacket> TYPE = new Type<>(ModResources.id("hand_motion"));
    public static final StreamCodec<FriendlyByteBuf, HandMotionPacket> STREAM_CODEC =
            StreamCodec.ofMember(HandMotionPacket::encode, HandMotionPacket::new);

    @Override
    public Type<HandMotionPacket> type() {
        return TYPE;
    }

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

    public static void handle(HandMotionPacket packet, IPayloadContext context) {
        Client.receive(packet);
    }

    private static final class Client {
        static void receive(HandMotionPacket packet) {
            HandClient.receive(packet);
        }
    }
}
