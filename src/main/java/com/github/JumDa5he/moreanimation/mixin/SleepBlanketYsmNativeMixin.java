package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sleepblanket.YsmBlanketVertexSampler;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 只替换本次被子快照对应的消费者；所有原生绘制调用仍照常完成。 */
@Pseudo
@Mixin(targets = "com.elfmcys.yesstevemodel.ooOOo000OOO0ooO0oo0ooooO", remap = false)
public abstract class SleepBlanketYsmNativeMixin {
    @ModifyVariable(method = "Oo0Oo0o00O00Oo0OOoOOoooo(Lcom/mojang/blaze3d/vertex/VertexConsumer;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/elfmcys/yesstevemodel/OOoOoooOOooO0o0000o0O0o0;"
            + "[F[FIIIIFFFF)V", at = @At("HEAD"), argsOnly = true, index = 0, require = 0)
    private static VertexConsumer moreanimation$blanketConsumer(VertexConsumer original) {
        return YsmBlanketVertexSampler.forward(original);
    }
}
