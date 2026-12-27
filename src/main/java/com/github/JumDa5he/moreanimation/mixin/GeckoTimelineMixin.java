package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.GeckoPlayback;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 对齐首个实际采样时刻。旧版本没有这一入口时仍走原生播放。
 */
@Mixin(value = AnimationController.class, remap = false)
public abstract class GeckoTimelineMixin {
    @ModifyVariable(method = "processCurrentAnimation(Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/controller/AnimationControllerContext;Lcom/github/tartaricacid/touhoulittlemaid/molang/runtime/ExpressionEvaluator;DDZZ)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private double moreanimation$alignFirstSample(double localTick) {
        return GeckoPlayback.align((AnimationController<?>) (Object) this, localTick);
    }
}
