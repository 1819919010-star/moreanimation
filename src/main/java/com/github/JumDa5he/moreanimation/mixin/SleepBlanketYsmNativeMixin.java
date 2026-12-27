package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sleepblanket.YsmBlanketVertexSampler;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import static com.github.JumDa5he.moreanimation.compat.ysm.YsmSignatures.*;

/**
 * 只替换本次被子快照对应的消费者；所有原生绘制调用仍照常完成。
 */
@Pseudo
@Mixin(targets = VERTICES, remap = false)
public abstract class SleepBlanketYsmNativeMixin {
    @ModifyVariable(method = DRAW_VERTICES, at = @At("HEAD"), argsOnly = true, index = 0)
    private static VertexConsumer moreanimation$blanketConsumer(VertexConsumer original) {
        return YsmBlanketVertexSampler.forward(original);
    }
}
