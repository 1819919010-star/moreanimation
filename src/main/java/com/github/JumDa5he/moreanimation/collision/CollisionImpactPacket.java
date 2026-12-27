package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/**
 * 服务端只同步碰撞瞬间的局部冲量；角度由固定时步弹簧在客户端求解。
 */
public record CollisionImpactPacket(int entityId, UUID uuid, ResourceLocation dimension, long tick,
                                    long sequence, float right, float forward, float strength,
                                    float torqueRight, float torqueUp, float torqueForward, float basisYaw,
                                    ManualContact manual,
                                    Grade grade, Vec3 travelOrigin, float stride) implements CustomPacketPayload {
    public static final Type<CollisionImpactPacket> TYPE = new Type<>(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("moreanimation", "collision_impact_packet"));
    public static final StreamCodec<FriendlyByteBuf, CollisionImpactPacket> STREAM_CODEC = StreamCodec.ofMember(CollisionImpactPacket::encode, CollisionImpactPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public enum Grade {LIGHT, WALK, SPRINT}

    public CollisionImpactPacket(int entityId, UUID uuid, ResourceLocation dimension, long tick, long sequence,
                                 float right, float forward, float strength, float torqueRight, float torqueUp, float torqueForward,
                                 float basisYaw, ManualContact manual) {
        this(entityId, uuid, dimension, tick, sequence, right, forward, strength, torqueRight, torqueUp, torqueForward, basisYaw, manual, Grade.LIGHT, null, 0);
    }

    private static long nextSequence;

    public record ManualContact(ForceSource source, UUID player, Vec3 point, HitRegion region,
                                String bone, Vec3 pivot, Vec3 localPoint, long snapshotTick, float up, int zone) {
        public ManualContact(ForceSource source, UUID player, Vec3 point, HitRegion region,
                             String bone, Vec3 pivot, Vec3 localPoint, long snapshotTick) {
            this(source, player, point, region, bone, pivot, localPoint, snapshotTick, 0, 0);
        }

        public ManualContact(ForceSource source, UUID player, Vec3 point, HitRegion region, String bone,
                             Vec3 pivot, Vec3 localPoint, long snapshotTick, float up) {
            this(source, player, point, region, bone, pivot, localPoint, snapshotTick, up, 0);
        }

        ManualContact withUp(float verticalDirection) {
            return new ManualContact(source, player, point, region, bone, pivot, localPoint, snapshotTick, verticalDirection, zone);
        }
    }

    public ForceSource source() {
        return manual == null ? ForceSource.ENTITY_COLLISION : manual.source();
    }

    public CollisionImpactPacket(int entityId, UUID uuid, ResourceLocation dimension, long tick, long sequence,
                                 float right, float forward, float strength, float torqueRight, float torqueUp, float torqueForward, float basisYaw) {
        this(entityId, uuid, dimension, tick, sequence, right, forward, strength, torqueRight, torqueUp, torqueForward, basisYaw, null);
    }

    public CollisionImpactPacket(int entityId, UUID uuid, ResourceLocation dimension, long tick, long sequence,
                                 float right, float forward, float strength, float torqueRight, float torqueUp, float torqueForward) {
        this(entityId, uuid, dimension, tick, sequence, right, forward, strength, torqueRight, torqueUp, torqueForward, Float.NaN);
    }

    /**
     * 使用发力瞬间的身体朝向重投影，右轴在零度时指向世界负 X。旧包沿用接收时的身体朝向。
     */
    public CollisionImpactPacket inBasis(float yaw) {
        return inBasis(yaw, yaw);
    }

    public CollisionImpactPacket inBasis(float yaw, float fallbackYaw) {
        float from = Float.isFinite(basisYaw) ? basisYaw : fallbackYaw;
        if (yaw == from) return this;
        double delta = Math.toRadians(yaw - from);
        double c = Math.cos(delta), s = Math.sin(delta);
        return new CollisionImpactPacket(entityId, uuid, dimension, tick, sequence,
                (float) (right * c - forward * s), (float) (right * s + forward * c), strength,
                (float) (torqueRight * c - torqueForward * s), torqueUp, (float) (torqueRight * s + torqueForward * c), yaw, manual, grade, travelOrigin, stride);
    }

    public static long send(EntityMaid maid, float right, float forward, float strength) {
        return send(maid, right, forward, strength, 0, 0, 0);
    }

    public static long send(EntityMaid maid, float right, float forward, float strength,
                            float torqueRight, float torqueUp, float torqueForward) {
        return send(maid, right, forward, strength, torqueRight, torqueUp, torqueForward, CollisionContacts.bodyYaw(maid), null);
    }

    static long send(EntityMaid maid, float right, float forward, float strength,
                     float torqueRight, float torqueUp, float torqueForward, float yaw, ManualContact manual) {
        return send(maid, right, forward, strength, torqueRight, torqueUp, torqueForward, yaw, manual, Grade.LIGHT, null, 0);
    }

    static long send(EntityMaid maid, float right, float forward, float strength, float torqueRight, float torqueUp, float torqueForward,
                     float yaw, ManualContact manual, Grade grade, Vec3 origin, float stride) {
        var packet = new CollisionImpactPacket(maid.getId(), maid.getUUID(), maid.level().dimension().location(),
                maid.level().getGameTime(), ++nextSequence, right, forward, strength, torqueRight, torqueUp, torqueForward, yaw, manual,
                grade, origin, stride);
        com.github.JumDa5he.moreanimation.sack.SackPhysics.impact(maid, packet);
        PacketDistributor.sendToPlayersTrackingEntity(maid, packet);
        return packet.sequence();
    }

    public CollisionImpactPacket(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readUUID(), buf.readResourceLocation(), buf.readVarLong(), buf.readVarLong(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), readManual(buf), buf.readEnum(Grade.class), buf.readBoolean() ? new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()) : null, buf.readFloat());
    }

    private static ManualContact readManual(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) return null;
        var source = buf.readBoolean() ? ForceSource.MANUAL_PULL : ForceSource.MANUAL_PUSH;
        UUID player = buf.readUUID();
        Vec3 point = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        HitRegion region = buf.readEnum(HitRegion.class);
        String bone = buf.readUtf(48);
        Vec3 pivot = point.add(new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat()));
        Vec3 local = new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
        return new ManualContact(source, player, point, region, bone, pivot, local, buf.readVarLong(), buf.readFloat(),
                region.appendage() ? buf.readUnsignedByte() : 0);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeUUID(uuid);
        buf.writeResourceLocation(dimension);
        buf.writeVarLong(tick);
        buf.writeVarLong(sequence);
        buf.writeFloat(right);
        buf.writeFloat(forward);
        buf.writeFloat(strength);
        buf.writeFloat(torqueRight);
        buf.writeFloat(torqueUp);
        buf.writeFloat(torqueForward);
        buf.writeFloat(basisYaw);
        buf.writeBoolean(manual != null);
        if (manual != null) {
            buf.writeBoolean(manual.source() == ForceSource.MANUAL_PULL);
            buf.writeUUID(manual.player());
            buf.writeDouble(manual.point().x);
            buf.writeDouble(manual.point().y);
            buf.writeDouble(manual.point().z);
            buf.writeEnum(manual.region());
            buf.writeUtf(manual.bone(), 48);
            Vec3 delta = manual.pivot().subtract(manual.point());
            buf.writeFloat((float) delta.x);
            buf.writeFloat((float) delta.y);
            buf.writeFloat((float) delta.z);
            buf.writeFloat((float) manual.localPoint().x);
            buf.writeFloat((float) manual.localPoint().y);
            buf.writeFloat((float) manual.localPoint().z);
            buf.writeVarLong(manual.snapshotTick());
            buf.writeFloat(manual.up());
            if (manual.region().appendage()) buf.writeByte(manual.zone());
        }
        buf.writeEnum(grade);
        buf.writeBoolean(travelOrigin != null);
        if (travelOrigin != null) {
            buf.writeDouble(travelOrigin.x);
            buf.writeDouble(travelOrigin.y);
            buf.writeDouble(travelOrigin.z);
        }
        buf.writeFloat(stride);
    }

    public void handle(IPayloadContext context) {
        context.enqueueWork(() -> Client.receive(this));

    }

    private static final class Client {
        static void receive(CollisionImpactPacket packet) {
            com.github.JumDa5he.moreanimation.collision.client.CollisionForceState.receive(packet);
        }
    }
}
