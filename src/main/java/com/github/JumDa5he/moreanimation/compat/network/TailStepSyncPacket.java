package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.TailStepClient;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

public record TailStepSyncPacket(MaidRef target, UUID player, UUID token, long start, String bone,
                                 boolean left, Vec3 point, boolean fixed, boolean ended) implements CustomPacketPayload {
    public static final Type<TailStepSyncPacket> TYPE = new Type<>(ModResources.id("tail_step_sync"));
    public static final StreamCodec<FriendlyByteBuf, TailStepSyncPacket> STREAM_CODEC =
            StreamCodec.ofMember(TailStepSyncPacket::encode, TailStepSyncPacket::new);

    @Override
    public Type<TailStepSyncPacket> type() {
        return TYPE;
    }

    public TailStepSyncPacket(FriendlyByteBuf b) {
        this(new MaidRef(b), b.readUUID(), b.readUUID(), b.readVarLong(), b.readUtf(48),
                b.readBoolean(), ForceSessionSyncPacket.point(b), b.readBoolean(), b.readBoolean());
    }

    public void encode(FriendlyByteBuf b) {
        target.encode(b);
        b.writeUUID(player);
        b.writeUUID(token);
        b.writeVarLong(start);
        b.writeUtf(bone, 48);
        b.writeBoolean(left);
        ForceSessionSyncPacket.point(b, point);
        b.writeBoolean(fixed);
        b.writeBoolean(ended);
    }

    public static void handle(TailStepSyncPacket packet, IPayloadContext context) {
        Client.receive(packet);
    }

    private static final class Client {
        static void receive(TailStepSyncPacket packet) {
            TailStepClient.receive(packet);
        }
    }
}
