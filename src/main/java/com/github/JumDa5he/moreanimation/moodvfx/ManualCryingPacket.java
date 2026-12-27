package com.github.JumDa5he.moreanimation.moodvfx;

import com.github.JumDa5he.moreanimation.compat.event.CryingEvent;
import com.github.JumDa5he.moreanimation.compat.network.MaidCommand;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * 终端仍使用原目标和归属约束，服务端统一维护手动泪水来源。
 */
public record ManualCryingPacket(int entityId, UUID maid, ResourceLocation dimension,
                                 boolean enabled) implements MaidCommand {
    public static final Type<ManualCryingPacket> TYPE = new Type<>(ModResources.id("manual_crying"));
    public static final StreamCodec<FriendlyByteBuf, ManualCryingPacket> STREAM_CODEC =
            StreamCodec.ofMember(ManualCryingPacket::encode, ManualCryingPacket::new);

    @Override
    public Type<ManualCryingPacket> type() {
        return TYPE;
    }

    public ManualCryingPacket(FriendlyByteBuf buffer) {
        this(buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(), buffer.readBoolean());
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(entityId);
        buffer.writeUUID(maid);
        buffer.writeResourceLocation(dimension);
        buffer.writeBoolean(enabled);
    }

    @Override
    public MaidRef target() {
        return new MaidRef(entityId, maid, dimension);
    }

    @Override
    public void apply(ServerPlayer player, EntityMaid target) {
        if (!player.isAlive() || !target.isAlive() || !player.getUUID().equals(target.getOwnerUUID())
                || player.distanceToSqr(target) > 256) return;
        CryingEvent.setManualCrying(target, enabled);
    }
}
