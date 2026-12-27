package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.ActivePushPullInput;
import com.github.JumDa5he.moreanimation.client.ClientMaidInbox;
import com.github.JumDa5he.moreanimation.collision.ForceSessionFrame;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.client.SustainedForcePose;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ForceSessionSyncPacket(ResourceLocation dimension,
                                     ForceSessionFrame frame) implements CustomPacketPayload {
    public static final Type<ForceSessionSyncPacket> TYPE = new Type<>(ModResources.id("force_session_sync_packet"));
    public static final StreamCodec<FriendlyByteBuf, ForceSessionSyncPacket> STREAM_CODEC =
            StreamCodec.ofMember(ForceSessionSyncPacket::encode, ForceSessionSyncPacket::new);

    @Override
    public Type<ForceSessionSyncPacket> type() {
        return TYPE;
    }

    public ForceSessionSyncPacket(FriendlyByteBuf buf) {
        this(buf.readResourceLocation(), read(buf));
    }

    static Vec3 point(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    static void point(FriendlyByteBuf buf, Vec3 p) {
        buf.writeDouble(p.x);
        buf.writeDouble(p.y);
        buf.writeDouble(p.z);
    }

    static Vec3 vector(FriendlyByteBuf buf) {
        return new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    static void vector(FriendlyByteBuf buf, Vec3 v) {
        buf.writeFloat((float) v.x);
        buf.writeFloat((float) v.y);
        buf.writeFloat((float) v.z);
    }

    private static ForceSessionFrame read(FriendlyByteBuf b) {
        var session = b.readUUID();
        var source = b.readUUID();
        int entity = b.readVarInt();
        var target = b.readUUID();
        long request = b.readVarLong(), tick = b.readVarLong(), start = b.readVarLong();
        boolean pull = b.readBoolean(), ended = b.readBoolean();
        HitRegion region = b.readEnum(HitRegion.class);
        int boneId = b.readUnsignedByte();
        String bone = b.readUtf(48);
        int model = b.readInt();
        Vec3 local = vector(b), initial = point(b), root = point(b);
        return new ForceSessionFrame(session, source, entity, target, request, tick, start, pull, ended, region,
                boneId, bone, model, local, initial, root.add(vector(b)), root.add(vector(b)),
                vector(b), vector(b), vector(b), b.readFloat(), b.readFloat(), b.readVarInt(), vector(b), vector(b),
                root, vector(b), b.readFloat(), b.readBoolean(), b.readBoolean(),
                new ForceSessionFrame.Traction(b.readFloat(), b.readFloat(), b.readFloat(), vector(b), b.readBoolean(), b.readBoolean()));
    }

    public void encode(FriendlyByteBuf b) {
        b.writeResourceLocation(dimension);
        var f = frame;
        b.writeUUID(f.sessionId());
        b.writeUUID(f.source());
        b.writeVarInt(f.targetId());
        b.writeUUID(f.target());
        b.writeVarLong(f.requestId());
        b.writeVarLong(f.tick());
        b.writeVarLong(f.startTick());
        b.writeBoolean(f.pull());
        b.writeBoolean(f.ended());
        b.writeEnum(f.region());
        b.writeByte(f.boneId());
        b.writeUtf(f.bone(), 48);
        b.writeInt(f.modelStamp());
        vector(b, f.local());
        point(b, f.initial());
        // 只压缩当前实体附近的偏移，远离起点后仍保留局部抓点精度。
        point(b, f.root());
        vector(b, f.anchor().subtract(f.root()));
        vector(b, f.grip().subtract(f.root()));
        vector(b, f.force());
        vector(b, f.torque());
        vector(b, f.rootVelocity());
        b.writeFloat((float) f.displacement());
        b.writeFloat((float) f.radius());
        b.writeVarInt(f.timeoutTicks());
        vector(b, f.dragAngles());
        vector(b, f.axialDirection());
        vector(b, f.rootAcceleration());
        b.writeFloat((float) f.interactionDistance());
        b.writeBoolean(f.grounded());
        b.writeBoolean(f.navigationPaused());
        var t = f.traction();
        b.writeFloat(t.transfer());
        b.writeFloat(t.extension());
        b.writeFloat(t.load());
        vector(b, t.swing());
        b.writeBoolean(t.carrying());
        b.writeBoolean(t.thrown());
    }

    public static void send(EntityMaid maid, ServerPlayer source, ForceSessionFrame frame) {
        var packet = new ForceSessionSyncPacket(maid.level().dimension().location(), frame);
        PacketDistributor.sendToPlayersTrackingEntity(maid, packet);
        if (frame.ended()) SessionAudience.finishUntracked(maid, source, packet);
    }

    public static void send(ServerPlayer player, ForceSessionFrame frame) {
        PacketDistributor.sendToPlayer(player,
                new ForceSessionSyncPacket(player.level().dimension().location(), frame));
    }

    public static void handle(ForceSessionSyncPacket packet, IPayloadContext context) {
        Client.receive(packet);
    }

    private static final class Client {
        static void receive(ForceSessionSyncPacket packet) {
            var level = Minecraft.getInstance().level;
            if (level == null || !level.dimension().location().equals(packet.dimension)) return;
            // 输入确认不必等旁观端完成实体创建，持续姿态按同一实体的消息顺序补发。
            var frame = packet.frame;
            ActivePushPullInput.receive(frame);
            var target = new MaidRef(frame.targetId(), frame.target(), packet.dimension);
            ClientMaidInbox.accept(target,
                    maid -> SustainedForcePose.accept(maid, frame));
        }
    }
}
