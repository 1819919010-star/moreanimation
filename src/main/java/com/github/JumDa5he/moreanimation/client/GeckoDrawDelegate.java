package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.IGeoRenderer;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.entity.LivingEntity;

/** 根骨入口只负责采样，递归交给当前渲染器，以保留其他模组对部件显隐的处理。 */
public interface GeckoDrawDelegate extends IGeoRenderer<LivingEntity> {
    void moreanimation$drawRoot(AnimatedGeoBone bone, PoseStack stack, VertexConsumer vertices,
                                int light, int overlay, float r, float g, float b, float a, Operation<Void> original);

    default void moreanimation$drawOriginalBone(AnimatedGeoBone bone, PoseStack stack, VertexConsumer vertices,
                                                int light, int overlay, float r, float g, float b, float a) {
        renderRecursively(bone, stack, vertices, light, overlay, r, g, b, a);
    }
}
