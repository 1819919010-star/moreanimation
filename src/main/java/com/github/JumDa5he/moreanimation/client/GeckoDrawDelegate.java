package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.IGeoRenderer;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.EModelRenderCycle;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.LivingEntity;

/** 仅在根骨骼入口采集女仆姿态，子骨骼、发光和附属模组的可见性仍由实际渲染器处理。 */
public interface GeckoDrawDelegate extends IGeoRenderer<LivingEntity> {
    @Override
    default void render(AnimatedGeoModel model, LivingEntity entity, float partial, RenderType type,
                        PoseStack stack, MultiBufferSource buffers, VertexConsumer vertices,
                        int light, int overlay, float r, float g, float b, float a) {
        if (!(entity instanceof EntityMaid)) {
            IGeoRenderer.super.render(model, entity, partial, type, stack, buffers, vertices, light, overlay, r, g, b, a);
            return;
        }
        // 保持本体先设置缓冲、再完成早期和晚期变换的顺序。只在顶层遍历时进入一次定位逻辑。
        setCurrentRTB(buffers);
        renderEarly(entity, stack, partial, buffers, vertices, light, overlay, r, g, b, a);
        if (buffers != null) vertices = buffers.getBuffer(type);
        renderLate(entity, stack, partial, buffers, vertices, light, overlay, r, g, b, a);
        for (AnimatedGeoBone root : model.topLevelBones()) {
            moreanimation$drawRoot(root, stack, vertices, light, overlay, r, g, b, a);
        }
        setCurrentModelRenderCycle(EModelRenderCycle.REPEATED);
    }

    void moreanimation$drawRoot(AnimatedGeoBone bone, PoseStack stack, VertexConsumer vertices,
                                int light, int overlay, float r, float g, float b, float a);

    // 必须动态分派。直接调用接口默认实现会绕过仙人掌伪装、尾饰及蛋糕的骨骼过滤。
    default void moreanimation$drawOriginalBone(AnimatedGeoBone bone, PoseStack stack, VertexConsumer vertices,
                                                int light, int overlay, float r, float g, float b, float a) {
        renderRecursively(bone, stack, vertices, light, overlay, r, g, b, a);
    }
}
