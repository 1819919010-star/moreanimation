package com.github.JumDa5he.moreanimation.collision;

import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/** 只向实际接触的玩家发送调试边沿；未开启诊断时不分配本消息。 */
public record CollisionContactDebugPacket(ResourceLocation dimension, int maidId, long tick, String phase,
                                          String velocity, String normal) implements CustomPacketPayload {
    public static final Type<CollisionContactDebugPacket> TYPE = new Type<>(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("moreanimation", "collision_contact_debug_packet"));
    public static final StreamCodec<FriendlyByteBuf, CollisionContactDebugPacket> STREAM_CODEC = StreamCodec.ofMember(CollisionContactDebugPacket::encode, CollisionContactDebugPacket::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void send(net.minecraft.world.entity.Entity source, EntityMaid maid, String phase, Vec3 vp, Vec3 vm, ContactImpact hit) {
        if (!(source instanceof ServerPlayer player)) return;
        String velocity = vp == null || vm == null ? "" : String.format(Locale.ROOT,
                "格/刻  玩家 (%+.3f,%+.3f)  女仆 (%+.3f,%+.3f)  相对 (%+.3f,%+.3f)",
                vp.x, vp.z, vm.x, vm.z, vp.x-vm.x, vp.z-vm.z);
        String normal = hit == null ? "" : String.format(Locale.ROOT,
                "世界法线 (%+.2f,%+.2f)  局部 (%+.2f,%+.2f)  接近 %.3f  强度 %.3f",
                hit.normalX(),hit.normalZ(),hit.localX(),hit.localZ(),hit.closingSpeed(),hit.strength());
        var packet = new CollisionContactDebugPacket(maid.level().dimension().location(), maid.getId(),
                maid.level().getGameTime(), phase, velocity, normal);
        PacketDistributor.sendToPlayer(player,packet);
    }

    public CollisionContactDebugPacket(FriendlyByteBuf b) {
        this(b.readResourceLocation(),b.readVarInt(),b.readVarLong(),b.readUtf(128),b.readUtf(192),b.readUtf(192));
    }
    public void encode(FriendlyByteBuf b) {
        b.writeResourceLocation(dimension); b.writeVarInt(maidId); b.writeVarLong(tick);
        b.writeUtf(phase,128); b.writeUtf(velocity,192); b.writeUtf(normal,192);
    }
    public void handle(IPayloadContext context) {
        context.enqueueWork(() -> Client.receive(this));

    }
    private static final class Client {
        static void receive(CollisionContactDebugPacket packet) {
            com.github.JumDa5he.moreanimation.collision.client.ClientCollisionTrace.contact(packet);
        }
    }
}
