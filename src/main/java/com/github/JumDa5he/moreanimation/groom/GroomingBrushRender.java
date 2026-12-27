package com.github.JumDa5he.moreanimation.groom;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * 刷头随接触点、切线和法线移动。顶点直接交给游戏批次，渲染状态由 RenderType 管理。
 */
public final class GroomingBrushRender {
    private static final int[] FACES = {
            0, 2, 6, 4, 1, 5, 7, 3, 0, 4, 5, 1,
            2, 3, 7, 6, 0, 1, 3, 2, 4, 6, 7, 5
    };

    private GroomingBrushRender() {
    }

    public static void draw(RenderLevelStageEvent event, Vec3 point, Vec3 normal, Vec3 direction) {
        Vec3 tangent = direction.subtract(normal.scale(direction.dot(normal))).normalize();
        if (tangent.lengthSqr() < .1) {
            Vec3 axis = Math.abs(normal.z) < .9 ? new Vec3(0, 0, 1) : new Vec3(1, 0, 0);
            tangent = normal.cross(axis).normalize();
        }
        Vec3 side = tangent.cross(normal).normalize();
        Vec3 origin = point.subtract(event.getCamera().getPosition());
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var layer = RenderType.debugQuads();
        var vertices = buffers.getBuffer(layer);
        Matrix4f brush = new Matrix4f(event.getPoseStack().last().pose())
                .translate((float) origin.x, (float) origin.y, (float) origin.z)
                .mul(new Matrix4f(
                        (float) side.x, (float) side.y, (float) side.z, 0,
                        (float) normal.x, (float) normal.y, (float) normal.z, 0,
                        (float) tangent.x, (float) tangent.y, (float) tangent.z, 0,
                        0, 0, 0, 1));
        box(vertices, brush, -.065f, .065f, .026f, .065f, -.075f, .075f, 128, 76, 39);
        box(vertices, brush, -.022f, .022f, .04f, .068f, .07f, .20f, 172, 111, 57);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                box(vertices, brush, x * .04f - .012f, x * .04f + .012f, .004f, .028f,
                        z * .045f - .014f, z * .045f + .014f, 235, 220, 163);
            }
        }
        buffers.endBatch(layer);
    }

    private static void box(VertexConsumer vertices, Matrix4f matrix, float x0, float x1, float y0, float y1,
                            float z0, float z1, int red, int green, int blue) {
        for (int index : FACES) {
            vertices.addVertex(matrix, (index & 1) == 0 ? x0 : x1, (index & 2) == 0 ? y0 : y1,
                    (index & 4) == 0 ? z0 : z1).setColor(red, green, blue, 255);
        }
    }
}
