package com.github.JumDa5he.moreanimation.sack.client;

import com.github.JumDa5he.moreanimation.moodvfx.client.MoodVisualClient;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackConfig;
import com.github.JumDa5he.moreanimation.sack.SackPhysics;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 当前实体的模型绘制结束便归还作用域，不在缓存中保留女仆或世界。
 */
public final class SackRender {
    private static final float YSM_OPEN_RIM_DROP = 1f / 16f;
    private static final java.util.Map<EntityMaid, SackPoseSpace> FITS = new java.util.WeakHashMap<>();
    private static Frame current, free;
    private static int depth;

    private static final class Frame {
        Frame next;
        EntityMaid maid;
        Object bodyModel;
        boolean open, sampled, hasRoot, drawn, ysm, pushed;
        SackPoseSpace space;
        int level;
        float unit;
        final Matrix4f inverse = new Matrix4f();
        final Vector3f neck = new Vector3f(), root = new Vector3f(), scratch = new Vector3f();
        final Quaternionf tilt = new Quaternionf();
    }

    private SackRender() {
    }

    public static void begin(Mob entity, PoseStack stack) {
        depth++;
        if (!(entity instanceof EntityMaid maid) || maid.isInvisible()) return;
        var state = MaidSackState.of(maid);
        if (!state.active() || !(state.open() ? SackConfig.OPEN_RENDER : SackConfig.CLOSED_RENDER).get()) return;
        Frame f = free;
        if (f == null) f = new Frame();
        else free = f.next;
        f.next = current;
        current = f;
        f.maid = maid;
        f.level = depth;
        f.open = state.open();
        f.sampled = f.hasRoot = f.drawn = f.ysm = f.pushed = false;
        f.space = FITS.computeIfAbsent(maid, ignored -> new SackPoseSpace());
        stack.last().pose().invert(f.inverse);
    }

    public static void applyPose(Mob entity, float partial, PoseStack stack) {
        if (!active() || current.maid != entity || current.pushed) return;
        Frame f = current;
        stack.pushPose();
        f.pushed = true;
        f.space.apply(f.maid, f.open, partial, stack);
        // 骨点先转回随袋旋转的坐标系，绘制外壳时才不会把相同的倒地角再算一遍。
        stack.last().pose().invert(f.inverse);
    }

    static void clearFits() {
        FITS.clear();
    }

    public static boolean active() {
        return current != null && current.level == depth;
    }

    public static boolean open() {
        return active() && current.open;
    }

    public static boolean hiddenFace() {
        return active() && !current.open;
    }

    public static boolean draws(EntityMaid maid) {
        return active() && current.maid == maid;
    }

    public static void bodyModel(EntityMaid maid, Object model) {
        if (draws(maid)) current.bodyModel = model;
    }

    public static boolean ownsModel(Object model) {
        return active() && model != null && current.bodyModel == model;
    }

    public static void acknowledge() {
        if (active()) current.drawn = true;
    }

    public static void acknowledgeYsm() {
        if (active()) {
            current.ysm = true;
            current.drawn = true;
        }
    }

    public static void pivot(PoseStack stack, float x, float y, float z, boolean neck) {
        if (!active()) return;
        Frame f = current;
        Vector3f v = f.scratch.set(x, y, z);
        stack.last().pose().transformPosition(v);
        f.inverse.transformPosition(v);
        if (!v.isFinite() || Math.abs(v.x) > 4 || Math.abs(v.z) > 4 || v.y < -.1f || v.y > 6) return;
        if (neck && v.y > .10f) {
            f.neck.set(v);
            f.sampled = true;
            stack.last().pose().transformDirection(v.set(1, 0, 0));
            float scale = f.inverse.transformDirection(v).length();
            f.unit = Float.isFinite(scale) ? Mth.clamp(scale, .1f, 4f) : 1;
        } else if (!neck) {
            f.root.set(v);
            f.hasRoot = true;
        }
    }

    public static void finish(Mob entity, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        try {
            if (active() && current.maid == entity && current.drawn) draw(current, partial, stack, buffers, light);
        } finally {
            if (active()) {
                Frame f = current;
                if (f.pushed) stack.popPose();
                current = f.next;
                f.maid = null;
                f.bodyModel = null;
                f.space = null;
                f.next = free;
                free = f;
            }
            depth--;
        }
    }

    private static void draw(Frame f, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        EntityMaid maid = f.maid;
        float height = SackPhysics.restHeight(maid), width = SackPhysics.restWidth(maid);
        float yaw = Mth.rotLerp(partial, maid.yBodyRotO, maid.yBodyRot);
        float unit = f.sampled ? f.unit : height / 1.5f;
        float topY = f.sampled ? f.neck.y : height * .76f;
        float x = f.hasRoot ? f.root.x : 0, z = f.hasRoot ? f.root.z : 0;
        float dx = f.sampled ? f.neck.x - x : 0, dz = f.sampled ? f.neck.z - z : 0;
        float bottom = .004f * unit, dy = Math.max(.13f, topY - bottom);
        float length = f.scratch.set(dx, dy, dz).length();
        f.scratch.div(length);
        f.tilt.rotationTo(0, 1, 0, f.scratch.x, f.scratch.y, f.scratch.z);
        float size = SackConfig.SCALE.get().floatValue();
        float radius = Mth.clamp(Math.max(.34f * unit, width * .58f), .12f, 1.8f) * size;
        float sackLength = length;
        if (!f.open) {
            sackLength += .45f * unit * size;
        } else if (f.ysm) {
            sackLength -= Math.min(YSM_OPEN_RIM_DROP * unit, length * .12f);
        }
        float depthRadius = radius * .86f;
        f.tilt.rotateY(-yaw * Mth.DEG_TO_RAD);
        f.space.fit(f.open, x, z, bottom, radius, sackLength, depthRadius, f.tilt);
        var phase = SackPhysics.of(maid).phase();
        if (phase == SackPhysics.Phase.FALLING || phase == SackPhysics.Phase.LYING || phase == SackPhysics.Phase.RECOVERING) {
            // 袋口下移不会移动头颈；头中心按原始颈点估计，云和雨仍保持世界竖直。
            f.tilt.transform(f.scratch.set(0, length + .20f * unit, 0)).add(x, bottom, z);
            MoodVisualClient.captureSackFallback(maid, buffers, stack.last().pose(), f.scratch, unit);
        }
        f.tilt.transformInverseUnit(0, 1, 0, f.scratch);
        stack.pushPose();
        try {
            stack.translate(x, bottom, z);
            stack.mulPose(f.tilt);
            stack.scale(radius, sackLength, depthRadius);
            SackMesh.draw(f.open, stack, buffers, light, f.scratch, radius, sackLength, depthRadius);
        } finally {
            stack.popPose();
        }
    }
}
