package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sack.client.SackHeadProfile;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.AbstractBedrockEntityModel;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractBedrockEntityModel.class)
public abstract class SackBedrockModelMixin {
    @Inject(method = "renderToBuffer", at = @At("HEAD"), cancellable = true)
    private void moreanimation$onlyMaidHead(PoseStack stack, VertexConsumer buffer, int light, int overlay,
                                            int color, CallbackInfo ci) {
        if ((Object) this instanceof BedrockModel<?> model && SackHeadProfile.bedrock(model, stack, buffer, light, overlay, color))
            ci.cancel();
    }
}
