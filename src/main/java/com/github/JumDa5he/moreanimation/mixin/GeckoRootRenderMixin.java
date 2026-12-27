package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.GeckoDrawDelegate;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.IGeoRenderer;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 只包裹顶层循环的调用点。子骨递归不经过这里，也不向实体渲染器添加同名覆盖方法。 */
@Mixin(IGeoRenderer.class)
public interface GeckoRootRenderMixin {
    @WrapOperation(method = "render", remap = false, at = @At(value = "INVOKE",
            target = "Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/geo/IGeoRenderer;renderRecursively(Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/geo/animated/AnimatedGeoBone;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V"))
    private void moreanimation$root(IGeoRenderer<?> renderer, AnimatedGeoBone bone, PoseStack stack, VertexConsumer buffer,
                                    int light, int overlay, float r, float g, float b, float a, Operation<Void> original) {
        if (renderer instanceof GeckoDrawDelegate delegate) {
            delegate.moreanimation$drawRoot(bone, stack, buffer, light, overlay, r, g, b, a, original);
        } else {
            original.call(renderer, bone, stack, buffer, light, overlay, r, g, b, a);
        }
    }
}
