package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import com.github.JumDa5he.moreanimation.collision.ForcePressCapture;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.LocalImpactProfile;
import com.github.JumDa5he.moreanimation.collision.ManualImpact;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = "moreanimation")
public record ActivePushPullRequestPacket(int targetId, UUID targetUuid, boolean pull, long sequence,
                                          ActivePushPullTarget.Claim claim) implements ServerCommand {
    public static final Type<ActivePushPullRequestPacket> TYPE = new Type<>(ModResources.id("active_push_pull_request_packet"));
    public static final StreamCodec<FriendlyByteBuf, ActivePushPullRequestPacket> STREAM_CODEC =
            StreamCodec.ofMember(ActivePushPullRequestPacket::encode, ActivePushPullRequestPacket::new);

    @Override
    public Type<ActivePushPullRequestPacket> type() {
        return TYPE;
    }

    private static final Map<UUID, Requests> REQUESTS = new HashMap<>();

    public ActivePushPullRequestPacket(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readUUID(), buf.readBoolean(), buf.readVarLong(), readClaim(buf));
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(targetId);
        buf.writeUUID(targetUuid);
        buf.writeBoolean(pull);
        buf.writeVarLong(sequence);
        writeClaim(buf, claim);
    }

    static void writeClaim(FriendlyByteBuf buf, ActivePushPullTarget.Claim claim) {
        buf.writeByte(claim.region().ordinal());
        buf.writeByte(claim.boneId());
        writeVector(buf, claim.offset());
        writeVector(buf, claim.pivotOffset());
        writeVector(buf, claim.local());
        buf.writeVarLong(claim.snapshotTick());
        buf.writeInt(claim.modelStamp());
        buf.writeFloat((float) claim.rayDistance());
        if (claim.region().appendage()) buf.writeUtf(claim.appendageBone(), 48);
    }

    static ActivePushPullTarget.Claim readClaim(FriendlyByteBuf buf) {
        int id = buf.readUnsignedByte();
        var regions = HitRegion.values();
        HitRegion region = id < regions.length ? regions[id] : null;
        return new ActivePushPullTarget.Claim(region, buf.readUnsignedByte(),
                readVector(buf), readVector(buf), readVector(buf), buf.readVarLong(), buf.readInt(), buf.readFloat(),
                region != null && region.appendage() ? buf.readUtf(48) : "");
    }

    private static Vec3 readVector(FriendlyByteBuf buf) {
        return new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    private static void writeVector(FriendlyByteBuf buf, Vec3 v) {
        buf.writeFloat((float) v.x);
        buf.writeFloat((float) v.y);
        buf.writeFloat((float) v.z);
    }

    @Override
    public boolean wellFormed() {
        return sequence > 0 && claim.region() != null;
    }

    public static boolean acceptGesture(ServerPlayer player, long sequence) {
        if (sequence <= 0 || player.isRemoved()) return false;
        Requests requests = REQUESTS.computeIfAbsent(player.getUUID(), ignored -> new Requests());
        return requests.accept(sequence, player.serverLevel().getServer().getTickCount());
    }

    @Override
    public void apply(ServerPlayer player) {
        if (!acceptGesture(player, sequence)) return;
        if (player.containerMenu != player.inventoryMenu) return;
        if (!(player.level().getEntity(targetId) instanceof EntityMaid maid) || !maid.getUUID().equals(targetUuid))
            return;
        var contact = ForcePressCapture.resolveTap(player, maid, sequence, claim, pull);
        if (contact == null) return;
        double strength = (pull ? CollisionReactionConfig.PULL_IMPULSE : CollisionReactionConfig.PUSH_IMPULSE).get();
        double gain = claim.region().multiplier() * LocalImpactProfile.of(claim.region()).magnitude(pull);
        ManualImpact.submit(player, maid, contact, Math.min(1, strength * gain));
    }

    /**
     * 按连接记录单调序号；同一拍容纳多次独立按键，超量请求在射线检测前丢弃。
     */
    static final class Requests {
        private static final int PER_TICK_LIMIT = 4;
        private long lastSequence;
        private int lastTick;
        private int count;

        boolean accept(long sequence, int tick) {
            if (sequence <= lastSequence) return false;
            lastSequence = sequence;
            if (tick != lastTick) {
                count = 0;
                lastTick = tick;
            }
            if (count >= PER_TICK_LIMIT) return false;
            count++;
            return true;
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) REQUESTS.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        REQUESTS.clear();
    }
}
