package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;

import net.minecraft.world.phys.Vec3;

public final class ManualImpact {
    private static final double EPSILON = 1e-7;

    private ManualImpact() {}

    /** 服务端用已校验的部位、交点和骨枢轴计算世界冲量；客户端不能指定方向和力度。 */
    public static long submit(ServerPlayer player, EntityMaid maid, CollisionImpactPacket.ManualContact contact, double magnitude) {
        float yaw = CollisionContacts.bodyYaw(maid);
        Vec3 ray = contact.point().subtract(player.getEyePosition());
        double length = ray.length();
        if (!Double.isFinite(length) || length <= EPSILON || !Double.isFinite(magnitude)
                || magnitude <= 0 || magnitude > 1 || !Float.isFinite(yaw)) return 0;
        Vec3 direction = ray.scale((contact.source() == ForceSource.MANUAL_PULL ? -1 : 1) / length);
        Vec3 lever = contact.point().subtract(contact.pivot());
        var impact = ContactImpact.resolve(direction.x, direction.y, direction.z, 0, (float)magnitude,
                yaw, lever.x, lever.y, lever.z);
        double scale = 1 / Math.max(1, Math.sqrt(impact.torqueRight()*impact.torqueRight()
                + impact.torqueUp()*impact.torqueUp() + impact.torqueForward()*impact.torqueForward()));
        return CollisionImpactPacket.send(maid, impact.localX(), impact.localZ(), impact.strength(),
                (float)(impact.torqueRight()*scale), (float)(impact.torqueUp()*scale),
                (float)(impact.torqueForward()*scale), yaw, contact.withUp((float)direction.y));
    }


}
