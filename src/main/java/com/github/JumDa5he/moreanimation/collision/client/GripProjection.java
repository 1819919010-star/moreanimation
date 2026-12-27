package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.ActivePushPullInput;
import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import com.github.JumDa5he.moreanimation.collision.GripViewConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static com.github.JumDa5he.moreanimation.collision.SustainedForceMath.*;

/** 仅在持有者第一人称补偿插值期间的横向误差。实体、碰撞箱和上报给服务端的抓点保持原位。 */
final class GripProjection {
    private Vec3 offset = Vec3.ZERO;
    private double time = Double.NaN;
    Vec3 rendered = Vec3.ZERO;

    boolean pending() { return offset.lengthSqr() > .000001; }

    /** 沿等半径圆弧的弦接近视线，急转越过画面侧边时逐渐交回服务端。 */
    static Vec3 toward(Vec3 point, Vec3 forward, double speed, Vec3 received) {
        double d = point.horizontalDistance();
        if (d < .4 || !Double.isFinite(d)) return Vec3.ZERO;
        double face = point.dot(forward) / d;
        if (!Double.isFinite(face) || face <= .12 || !(speed > 0)) return Vec3.ZERO;
        double x = forward.x * d - point.x, y = forward.y * d, z = forward.z * d - point.z;
        // 区分视角变化和已同步、尚未插值到位的位移。只有同向的真实进度可以额外抵消网络滞后。
        double along = (received.x * x + received.y * y + received.z * z) / Math.max(.001, Math.sqrt(x * x + z * z));
        if (!Double.isFinite(along)) return Vec3.ZERO;
        double arrived = Math.min(.57, Math.min(.26*d, speed*.80)) * smooth(.025, .50, along);
        double max = Math.min(.60, Math.min(.24*d, speed)) + Math.min(arrived, Math.max(0, along));
        return limited(x * .91, y * .91, z * .91, max).scale(smooth(.12, .46, face));
    }

    Vec3 follow(EntityMaid maid, SustainedForcePose hold, Vec3 origin, Vec3 material, float partial) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var camera = mc.gameRenderer.getMainCamera();
        if (!GripViewConfig.FOLLOW.get() || player == null || !player.getUUID().equals(hold.frame.source()) || camera.getEntity() != player
                || !mc.options.getCameraType().isFirstPerson() || !mc.isWindowActive() || mc.screen != null
                || maid.isSleeping() || maid.isPassenger() || maid.isRemoved() || maid.horizontalCollision
                || player.getEyePosition(partial).distanceToSqr(camera.getPosition()) > .25) return clear();

        double now = maid.tickCount + (double)partial;
        double dt = now - time;
        time = now;
        if (!(dt >= 0 && dt < 3)) {
            offset = Vec3.ZERO;
            dt = 1;
        }
        Vec3 aim = Vec3.ZERO;
        var input = ActivePushPullInput.debugFrame();
        boolean held = input != null && hold.frame.sessionId().equals(input.sessionId())
                && hold.drives() && hold.frame.traction().carrying() && !hold.frame.grounded();
        if (held) {
            double yaw = Math.toRadians(camera.getYRot());
            Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
            Vec3 relative = material.subtract(camera.getPosition());
            double weight = smooth(.22, .93, hold.suspension.air(partial)) * hold.suspension.load(partial);
            long age = maid.level().getGameTime() - hold.frame.tick();
            // 实体移动包的基准比牵引同步包更新得更勤。零增量只读取已接收的位置，不改写插值或实体。
            Vec3 received = maid.getPositionCodec().decode(0, 0, 0).subtract(origin);
            if (age < -1 || age > 5 || received.lengthSqr() > 4) received = Vec3.ZERO;
            aim = toward(relative, forward, CollisionReactionConfig.SWING_SPEED.get(), received).scale(weight);
        }
        // 松开后用两三刻平滑交还，不能让模型从手指位置突然跳回网络插值点。
        double response = 1 - Math.exp(-(held ? 5.4 : 1.12)*dt);
        offset = approach(offset, aim, response, (held ? 1.03 : .49) * dt);
        if (!pending()) return offset = Vec3.ZERO;
        var box = maid.getBoundingBox().move(origin.x - maid.getX(), origin.y - maid.getY(), origin.z - maid.getZ()).deflate(.003);
        Vec3 moved = material.add(offset);
        if (!maid.level().noCollision(maid, box.expandTowards(offset))
                || blocked(player, material, moved) || blocked(player, camera.getPosition(), moved)) return clear();
        return offset;
    }

    static boolean blocked(net.minecraft.world.entity.player.Player player, Vec3 start, Vec3 end) {
        return player.level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS;
    }

    private Vec3 clear() {
        time = Double.NaN;
        return offset = Vec3.ZERO;
    }
}
