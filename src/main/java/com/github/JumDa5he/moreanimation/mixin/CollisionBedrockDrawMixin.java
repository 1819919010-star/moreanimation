package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.AbstractBedrockEntityModel;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 根骨真正开始绘制时复读，能发现主体入口之后、进入模型之前的覆盖。 */
@Mixin(AbstractBedrockEntityModel.class)
public abstract class CollisionBedrockDrawMixin {
    @Inject(method="renderToBuffer", at=@At(value="INVOKE", target="Ljava/util/List;iterator()Ljava/util/Iterator;", remap=false))
    private void moreanimation$verify(PoseStack stack, VertexConsumer vertices, int light, int overlay,
                                      float red, float green, float blue, float alpha, CallbackInfo ci) {
        if ((Object)this instanceof BedrockModel<?> model) CollisionModelOverlay.beforeDraw(model);
    }
}
