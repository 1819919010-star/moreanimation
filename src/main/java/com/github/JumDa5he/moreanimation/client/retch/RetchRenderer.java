package com.github.JumDa5he.moreanimation.client.retch;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * 五色共用宽条外壳，色带之间共边且没有内侧面；保持世界几何、深度测试和透明材质。
 */
final class RetchRenderer {
    private static final RenderType TYPE = RenderType.entityTranslucent(ModResources.vanilla("textures/block/white_concrete.png"));
    private static final int ALL_LANES = (1 << RetchTuning.STREAM_COUNT) - 1;

    private RetchRenderer() {
    }

    static void drawAttached(RetchClient.Emitter state, float partial, MultiBufferSource buffers, long tick) {
        float strength = RetchTuning.strength(tick + partial - state.start, state.opening);
        if (strength <= 0) return;
        var pose = EffectRenderContext.viewPose();
        Vec3 camera = EffectRenderContext.camera();
        ribbon(buffers.getBuffer(TYPE), pose.pose(), pose.normal(), null,
                state.mouth.x - camera.x, state.mouth.y - camera.y, state.mouth.z - camera.z,
                state.mouthSide.x, state.mouthSide.y, state.mouthSide.z,
                RetchTuning.streamLength(strength), RetchTuning.ALPHA, state.light, ALL_LANES, state.laneLengths);
    }

    static void drawDrop(RetchClient.Drop drop, VertexConsumer vertices, TextureAtlasSprite sprite, Vec3 camera, float partial) {
        double x = Mth.lerp(partial, drop.prevX, drop.x), y = Mth.lerp(partial, drop.prevY, drop.y), z = Mth.lerp(partial, drop.prevZ, drop.z);
        if (camera.distanceToSqr(x, y, z) > RetchTuning.VIEW_DISTANCE_SQUARED) return;
        float fade = Mth.clamp((RetchTuning.LIFETIME - drop.age - partial) / 5f, 0f, 1f);
        ribbon(vertices, null, null, sprite, x - camera.x, y - camera.y + drop.length / 2, z - camera.z,
                drop.sideX, drop.sideY, drop.sideZ, drop.length, fade * RetchTuning.ALPHA, drop.light, drop.lanes, null);
    }

    private static float height(int lane, float length, int lanes, float[] lengths) {
        if (lane < 0 || lane >= RetchTuning.STREAM_COUNT || (lanes & 1 << lane) == 0) return 0;
        return lengths == null ? length : Math.min(length, lengths[lane]);
    }

    private static void ribbon(VertexConsumer v, Matrix4f m, Matrix3f n, TextureAtlasSprite sprite, double x, double y, double z,
                               double sx, double sy, double sz, float length, float alpha, int light,
                               int lanes, float[] lengths) {
        double horizontal = Math.sqrt(sx * sx + sz * sz);
        if (horizontal < 1e-5 || length <= 0) return;
        float dx = (float) (-sz / horizontal), dz = (float) (sx / horizontal);
        float ox = dx * RetchTuning.RIBBON_DEPTH / 2, oz = dz * RetchTuning.RIBBON_DEPTH / 2;
        float tx = (float) (-sx * sy / horizontal), ty = (float) horizontal, tz = (float) (-sz * sy / horizontal);
        for (int lane = 0; lane < RetchTuning.STREAM_COUNT; lane++) {
            float h = height(lane, length, lanes, lengths);
            if (h <= 0) continue;
            // 相邻两色直接使用同一个边界函数，转头后也不会产生方盒之间的缝隙或交叉。
            float left = RetchTuning.bandEdge(lane), right = RetchTuning.bandEdge(lane + 1);
            float lx = (float) (x + sx * left), ly = (float) (y + sy * left), lz = (float) (z + sz * left);
            float rx = (float) (x + sx * right), ry = (float) (y + sy * right), rz = (float) (z + sz * right);
            var color = RetchTuning.color(lane);
            quad(v, m, n, sprite, lx + ox, ly, lz + oz, lx + ox, ly - h, lz + oz, rx + ox, ry - h, rz + oz, rx + ox, ry, rz + oz, dx, 0, dz, alpha, light, .96f, color);
            quad(v, m, n, sprite, rx - ox, ry, rz - oz, rx - ox, ry - h, rz - oz, lx - ox, ly - h, lz - oz, lx - ox, ly, lz - oz, -dx, 0, -dz, alpha, light, .85f, color);
            quad(v, m, n, sprite, lx - ox, ly, lz - oz, lx + ox, ly, lz + oz, rx + ox, ry, rz + oz, rx - ox, ry, rz - oz, tx, ty, tz, alpha, light, 1, color);
            quad(v, m, n, sprite, lx + ox, ly - h, lz + oz, lx - ox, ly - h, lz - oz, rx - ox, ry - h, rz - oz, rx + ox, ry - h, rz + oz, -tx, -ty, -tz, alpha, light, .82f, color);
            float leftHeight = height(lane - 1, length, lanes, lengths);
            float rightHeight = height(lane + 1, length, lanes, lengths);
            // 只封真正露出的外缘，内部共享面不绘制，避免透明色带接缝变暗或闪烁。
            if (leftHeight < h) quad(v, m, n, sprite, lx - ox, ly - leftHeight, lz - oz, lx - ox, ly - h, lz - oz,
                    lx + ox, ly - h, lz + oz, lx + ox, ly - leftHeight, lz + oz,
                    (float) (-sx / horizontal), 0, (float) (-sz / horizontal), alpha, light, .90f, color);
            if (rightHeight < h) quad(v, m, n, sprite, rx + ox, ry - rightHeight, rz + oz, rx + ox, ry - h, rz + oz,
                    rx - ox, ry - h, rz - oz, rx - ox, ry - rightHeight, rz - oz,
                    (float) (sx / horizontal), 0, (float) (sz / horizontal), alpha, light, 1, color);
        }
    }

    private static void quad(VertexConsumer v, Matrix4f m, Matrix3f n, TextureAtlasSprite sprite,
                             float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz, float dx, float dy, float dz,
                             float nx, float ny, float nz, float alpha, int light, float shade, RetchTuning.StreamColor color) {
        vertex(v, m, n, sprite, ax, ay, az, 0, 0, nx, ny, nz, alpha, light, shade, color);
        vertex(v, m, n, sprite, bx, by, bz, 1, 0, nx, ny, nz, alpha, light, shade, color);
        vertex(v, m, n, sprite, cx, cy, cz, 1, 1, nx, ny, nz, alpha, light, shade, color);
        vertex(v, m, n, sprite, dx, dy, dz, 0, 1, nx, ny, nz, alpha, light, shade, color);
    }

    private static void vertex(VertexConsumer v, Matrix4f m, Matrix3f n, TextureAtlasSprite sprite, float x, float y, float z, float u, float t,
                               float nx, float ny, float nz, float alpha, int light, float shade, RetchTuning.StreamColor color) {
        if (sprite != null) {
            // 粒子图集使用自身纹理范围与粒子顶点格式，光照由原有液滴持有。
            v.vertex(x, y, z).uv(u == 0 ? sprite.getU0() : sprite.getU1(), t == 0 ? sprite.getV0() : sprite.getV1())
                    .color(color.red() * shade, color.green() * shade, color.blue() * shade, alpha).uv2(light).endVertex();
            return;
        }
        v.vertex(m, x, y, z).color(color.red() * shade, color.green() * shade, color.blue() * shade, alpha)
                .uv(u, t).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(n, nx, ny, nz).endVertex();
    }
}
