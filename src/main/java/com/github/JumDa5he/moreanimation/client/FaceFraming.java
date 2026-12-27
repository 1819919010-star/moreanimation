package com.github.JumDa5he.moreanimation.client;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/**
 * 进入互动后用眼睛和耳尖的投影校准镜头。拖动前锁定，不写入玩家自身的视角。
 */
public final class FaceFraming {
    private static CameraType previous;
    private static int target = -1;
    private static int start;
    private static float pitch;
    private static boolean locked;

    private FaceFraming() {
    }

    static void begin(int id, boolean ysm) {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (previous == null) previous = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        target = id;
        start = mc.player.tickCount;
        pitch = ysm ? 2 : 5;
        locked = false;
    }

    public static float pitch(Entity camera, float original) {
        if (target < 0 || camera != Minecraft.getInstance().player) return original;
        return pitch;
    }

    static void fit(int id, double top, double bottom, float verticalScale) {
        if (locked || target != id || !(verticalScale > 0) || !Double.isFinite(top + bottom)) return;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        int age = player.tickCount - start;
        // 等客户端完成摆位的插值。按投影视角换算角度，兼容不同视野和模型比例。
        if (age < 3) return;
        if (age > 15) {
            lock();
            return;
        }
        double upper = Math.atan((2 * top - 1) / verticalScale);
        double lower = Math.atan((2 * bottom - 1) / verticalScale);
        float correction = (float) Math.toDegrees((upper + lower) * .5);
        if (Math.abs(correction) < 1.1f) return;
        pitch = Mth.clamp(pitch + Mth.clamp(correction * .56f, -14, 14), -55, 72);
    }

    static void lock() {
        locked = true;
    }

    static void end() {
        target = -1;
        if (previous != null) Minecraft.getInstance().options.setCameraType(previous);
        previous = null;
    }
}
