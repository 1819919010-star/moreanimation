package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.TailStepClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

public record TailStepSyncPacket(MaidRef target, UUID player, UUID token, long start, String bone,
                                 boolean left, Vec3 point, boolean fixed, boolean ended) {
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

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> TailStepClient.receive(this));
        context.setPacketHandled(true);
    }
}
