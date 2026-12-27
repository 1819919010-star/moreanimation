package com.github.JumDa5he.moreanimation.moodvfx.client;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualState.Effect;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualState.Snapshot;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * 缓存材质与四边形布局，保持世界竖直和正常深度测试，不修改天气或模型。
 */
public final class MoodVisualRenderer {
    private static final RenderType CLOUD = type("cloud_pixels"), EXCLAMATION = type("exclamation"),
            ANGER = type("anger"), SPEECHLESS = type("speechless");
    private static final RenderType SUN = type("sun"), RAINBOW = type("rainbow"), QUESTION = type("question_mark"), DROP = type("rain_drop");
    private static final Matrix3f NORMAL = new Matrix3f();

    private static RenderType type(String name) {
        return RenderType.entityTranslucent(ModResources.id("textures/moodvfx/" + name + ".png"));
    }

    private MoodVisualRenderer() {
    }

    static void draw(EntityMaid maid, MoodVisualClient.Entry e, float partial, MultiBufferSource buffers, int light) {
        var level = maid.level();
        var packet = e.packet;
        var view = EffectRenderContext.viewPose();
        Matrix4f matrix = view.pose();
        NORMAL.set(view.normal());
        Vec3 camera = EffectRenderContext.camera();
        Vec3 top = MoodVisualClient.head(maid, e, partial);
        double distance = camera.distanceToSqr(top);
        if (distance > 48 * 48) return;
        double dx = camera.x - top.x, dz = camera.z - top.z, length = Math.sqrt(dx * dx + dz * dz);
        float rx = length > 1e-5 ? (float) (dz / length) : 1, rz = length > 1e-5 ? (float) (-dx / length) : 0;
        boolean hasCloud = MoodVisualClient.activeLayer(packet, Effect.SAD_RAIN_CLOUD, level.getGameTime()) != null;
        // 各来源先在服务端合并为每种效果一层，共用一次头部取样及固定雨滴槽位。
        for (int layerIndex = 0; layerIndex < packet.layers().size(); layerIndex++) {
            Snapshot p = packet.layers().get(layerIndex);
            if (!p.active(level.getGameTime())) continue;
            double age = level.getGameTime() + partial - p.startServerTick();
            float s = e.scale, alpha = alpha(p, level.getGameTime() + partial);
            if (alpha <= 0) continue;
            float size = s * (.88f + .12f * Mth.clamp((float) age / 6, 0, 1));
            double x = top.x - camera.x, z = top.z - camera.z, y = top.y + .45 * s - camera.y;
            // 持续表情只在真正结束时淡出，进入淡出不会突然改变原来的锚点高度。
            if (p.duration() > 0 && p.fadeStartTick() < 0) y += .12 * Mth.clamp(age / p.duration(), 0, 1);
            if (p.effect() == Effect.SAD_RAIN_CLOUD) {

                quad(buffers.getBuffer(CLOUD), matrix, x, y, z, rx, rz, .94f * size, .46f * size, alpha, LightTexture.FULL_BRIGHT);
                if (distance <= 32 * 32) for (int i = 0; i < 8; i++)
                    if (e.rainAge[i] < 12) {
                        float a = (1 - (e.rainAge[i] + partial) / 12f) * alpha;
                        quad(buffers.getBuffer(DROP), matrix, e.rainX[i] - camera.x,
                                e.rainY[i] - camera.y - partial * (.019 + e.rainAge[i] * .0015), e.rainZ[i] - camera.z,
                                rx, rz, .016f * s, .07f * s, a, light);
                    }
            } else if (p.effect() == Effect.EXCLAMATION) {

                quad(buffers.getBuffer(EXCLAMATION), matrix, x, y + Math.sin(age * .18) * .025 * s, z,
                        rx, rz, .22f * size, .38f * size, alpha, LightTexture.FULL_BRIGHT);
            } else if (p.effect() == Effect.ANGER) {

                double shake = Math.sin(age * 1.5) * .012 * s * Math.max(0, 1 - age / 12);
                for (int i = 0; i < 3; i++) {
                    double side = (i - 1) * .38 * size + shake;
                    float glyph = (i == 1 ? .19f : .24f) * size;
                    quad(buffers.getBuffer(ANGER), matrix, x + rx * side,
                            y + (i == 1 ? .11 : -.18) * size, z + rz * side, rx, rz, glyph, glyph, alpha, LightTexture.FULL_BRIGHT);
                }
            } else if (p.effect() == Effect.SPEECHLESS) {

                for (int side = -1; side <= 1; side += 2) {
                    double offset = side * .39 * size;
                    quad(buffers.getBuffer(SPEECHLESS), matrix, x + rx * offset,
                            y - (side == 1 ? .19 : .13) * size, z + rz * offset, rx, rz, (side == 1 ? .27f : -.24f) * size,
                            .34f * size, alpha, LightTexture.FULL_BRIGHT);
                }
            } else if (p.effect() == Effect.SUNNY_RAINBOW) {

                if (hasCloud) {
                    x += rx * .84 * size;
                    z += rz * .84 * size;
                    y += .10 * size;
                }
                quad(buffers.getBuffer(RAINBOW), matrix, x + rx * .12 * size, y - .06 * size, z + rz * .12 * size,
                        rx, rz, .66f * size, .4f * size, alpha, light);
                quad(buffers.getBuffer(SUN), matrix, x - rx * .20 * size + dx / Math.max(length, 1) * .005,
                        y + .08 * size, z - rz * .20 * size + dz / Math.max(length, 1) * .005, rx, rz, .36f * size, .36f * size, alpha, light);
            } else if (p.effect() == Effect.QUESTION) {

                y += Math.sin(age * .18) * .025 * s;
                quad(buffers.getBuffer(QUESTION), matrix, x, y, z, rx, rz, .26f * size, .36f * size, alpha, light);
                if (p.questionCount() == 2) quad(buffers.getBuffer(QUESTION), matrix,
                        x + rx * .24 * size, y + .12 * size, z + rz * .24 * size, rx, rz, .18f * size, .25f * size, alpha, light);
            }
        }
    }

    private static float alpha(Snapshot layer, double now) {
        double age = now - layer.startServerTick();
        float alpha = Mth.clamp((float) (age / 5), 0, 1);
        if (layer.duration() > 0) {
            double end = layer.startServerTick() + (long) layer.duration();
            double fadeDuration = layer.fadeStartTick() >= 0 ? end - layer.fadeStartTick() : 12;
            alpha *= Mth.clamp((float) ((end - now) / Math.max(1, fadeDuration)), 0, 1);
        }
        return alpha;
    }

    private static void quad(VertexConsumer v, Matrix4f m, double x, double y, double z,
                             float rx, float rz, float w, float h, float alpha, int light) {
        float hx = rx * Math.abs(w) / 2, hz = rz * Math.abs(w) / 2, hh = h / 2;
        float left = w < 0 ? 1 : 0, right = 1 - left;
        vertex(v, m, x - hx, y + hh, z - hz, left, 0, alpha, light, rx, rz);
        vertex(v, m, x - hx, y - hh, z - hz, left, 1, alpha, light, rx, rz);
        vertex(v, m, x + hx, y - hh, z + hz, right, 1, alpha, light, rx, rz);
        vertex(v, m, x + hx, y + hh, z + hz, right, 0, alpha, light, rx, rz);
    }

    private static void vertex(VertexConsumer v, Matrix4f m, double x, double y, double z,
                               float u, float t, float alpha, int light, float rx, float rz) {
        v.vertex(m, (float) x, (float) y, (float) z).color(1, 1, 1, alpha).uv(u, t).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light).normal(NORMAL, -rz, 0, rx).endVertex();
    }
}
