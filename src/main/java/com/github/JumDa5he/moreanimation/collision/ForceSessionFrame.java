package com.github.JumDa5he.moreanimation.collision;

import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** 服务端认可的一个持续受力采样；坐标、力和力矩沿世界轴，local 为锁定骨骼的局部交点。 */
public record ForceSessionFrame(UUID sessionId, UUID source, int targetId, UUID target, long requestId,
                                long tick, long startTick, boolean pull, boolean ended, HitRegion region,
                                int boneId, String bone, int modelStamp, Vec3 local, Vec3 initial,
                                Vec3 anchor, Vec3 grip, Vec3 force, Vec3 torque, Vec3 rootVelocity,
                                double displacement, double radius, int timeoutTicks,
                                Vec3 dragAngles, Vec3 axialDirection, Vec3 root, Vec3 rootAcceleration,
                                double interactionDistance, boolean grounded, boolean navigationPaused,
                                Traction traction) {
    /** 局部向上级传力比例、骨链展开程度、垂直负载、支点相对重心的横向偏差。 */
    public record Traction(float transfer, float extension, float load, Vec3 swing, boolean carrying, boolean thrown) {}
}
