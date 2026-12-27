package com.github.JumDa5he.moreanimation.facecake;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CakeBlock;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * 每次资源加载只展开一次原版七阶段蛋糕；渲染时直接读取固定顶点资料。
 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class FaceCakeModelCache {
    private record Mesh(BakedModel model, float[] vertices, float[] normals) {
    }

    private static Mesh[] stages;
    private static final Vector3f NORMAL = new Vector3f();
    private static long rebuilds, draws;

    private FaceCakeModelCache() {
    }

    public static void clear() {
        stages = null;
    }

    @SubscribeEvent
    public static void baked(ModelEvent.BakingCompleted event) {
        // 使用本轮已完成烘焙的模型表，不从尚未应用的新旧管理器混取模型。
        load(event.getModels());
    }

    private static void load(java.util.Map<net.minecraft.client.resources.model.ModelResourceLocation, BakedModel> baked) {
        var values = CakeBlock.BITES.getPossibleValues();
        stages = new Mesh[values.stream().mapToInt(Integer::intValue).max().orElse(6) + 1];
        RandomSource random = RandomSource.create(42);
        for (int stage : values) {
            var state = Blocks.CAKE.defaultBlockState().setValue(CakeBlock.BITES, stage);
            var model = baked == null ? Minecraft.getInstance().getBlockRenderer().getBlockModel(state) : baked.get(BlockModelShaper.stateToModelLocation(state));
            if (model == null) continue;
            List<BakedQuad> quads = new ArrayList<>();
            for (Direction side : Direction.values()) {
                random.setSeed(42);
                quads.addAll(model.getQuads(state, side, random, ModelData.EMPTY, null));
            }
            random.setSeed(42);
            quads.addAll(model.getQuads(state, null, random, ModelData.EMPTY, null));
            float[] vertices = new float[quads.size() * 4 * 5], normals = new float[quads.size() * 3];
            int v = 0, n = 0;
            for (var quad : quads) {
                var direction = quad.getDirection();
                normals[n++] = direction.getStepX();
                normals[n++] = direction.getStepY();
                normals[n++] = direction.getStepZ();
                int[] data = quad.getVertices();
                int stride = data.length / 4;
                for (int i = 0; i < 4; i++) {
                    int start = i * stride;
                    vertices[v++] = Float.intBitsToFloat(data[start]);
                    vertices[v++] = Float.intBitsToFloat(data[start + 1]);
                    vertices[v++] = Float.intBitsToFloat(data[start + 2]);
                    vertices[v++] = Float.intBitsToFloat(data[start + 4]);
                    vertices[v++] = Float.intBitsToFloat(data[start + 5]);
                }
            }
            stages[stage] = new Mesh(model, vertices, normals);
        }
        rebuilds++;
    }

    public static void draw(int stage, PoseStack.Pose pose, VertexConsumer buffer, int light) {
        if (stages == null) load(null);
        if (stage < 0 || stage >= stages.length) return;
        Mesh mesh = stages[stage];
        if (mesh == null) return;
        draws++;
        float[] vertices = mesh.vertices;
        for (int quad = 0; quad < mesh.normals.length / 3; quad++) {
            int n = quad * 3;
            pose.normal().transform(NORMAL.set(mesh.normals[n], mesh.normals[n + 1], mesh.normals[n + 2])).normalize();
            for (int vertex = 0; vertex < 4; vertex++) {
                int i = quad * 20 + vertex * 5;
                buffer.addVertex(pose.pose(), vertices[i], vertices[i + 1], vertices[i + 2]).setColor(255, 255, 255, 255)
                        .setUv(vertices[i + 3], vertices[i + 4]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                        .setNormal(NORMAL.x, NORMAL.y, NORMAL.z);
            }
        }
    }

    public static String metrics() {
        return "models=" + (stages == null ? 0 : stages.length) + " rebuilds=" + rebuilds + " draws=" + draws;
    }
}
