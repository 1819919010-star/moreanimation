package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.MaidAmbientReactionEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.function.Supplier;

/** 已支持动作的时间快照，普通同步和晚追踪共用服务端原始起点。 */
public record AmbientBodySnapshotPacket(int entityId, UUID entityUuid, ResourceLocation dimension,
                                        String action, long start, int duration, int priority) {
    public AmbientBodySnapshotPacket(FriendlyByteBuf buffer) {
        this(buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(), buffer.readUtf(64),
                buffer.readLong(), buffer.readVarInt(), buffer.readVarInt());
    }
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(entityId); buffer.writeUUID(entityUuid); buffer.writeResourceLocation(dimension);
        buffer.writeUtf(action,64); buffer.writeLong(start); buffer.writeVarInt(duration); buffer.writeVarInt(priority);
    }
    public void handle(Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> Client.apply(this));
        context.get().setPacketHandled(true);
    }
    private static final class Client {
        static void apply(AmbientBodySnapshotPacket packet) {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            if (level == null || !packet.dimension.equals(level.dimension().location())
                    || !(level.getEntity(packet.entityId) instanceof EntityMaid maid)
                    || !packet.entityUuid.equals(maid.getUUID()) || !maid.isAlive() || maid.isRemoved()
                    || !(MaidAmbientReactionEvent.isReaction(packet.action) || "thunder_curl_sleep".equals(packet.action)
                    || com.github.JumDa5he.moreanimation.compat.animation.KneelRetchActions.isAction(packet.action))
                    || packet.duration <= 0 || packet.start > level.getGameTime()+20
                    || level.getGameTime()-packet.start >= packet.duration) return;
            MaidAnimationData.clientStartAt(maid, packet.action, packet.start, packet.duration, packet.priority);
        }
    }
}
