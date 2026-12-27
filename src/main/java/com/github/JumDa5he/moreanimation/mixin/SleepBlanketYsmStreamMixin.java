package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sleepblanket.YsmBlanketVertexSampler;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 被子的可选原生顶点入口，不改普通动画桥及其恢复次序。 */
@Pseudo
@Mixin(targets = "com.elfmcys.yesstevemodel.OOoo0o0oO000ooO0Oo00OoOo", remap = false)
public abstract class SleepBlanketYsmStreamMixin {
    private static final String RENDER = "Oo0Oo0o00O00Oo0OOoOOoooo(Lcom/elfmcys/yesstevemodel/o0O0oOooOo0OoOo0oOo00O00;"
            + "Lnet/minecraft/resources/ResourceLocation;FFLcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    @Inject(method = RENDER, require = 0, at = @At(value = "INVOKE", target =
            "Lcom/elfmcys/yesstevemodel/OOoo0o0oO000ooO0Oo00OoOo;Oo0Oo0o00O00Oo0OOoOOoooo("
                    + "Lcom/elfmcys/yesstevemodel/OOOO0O0O000O000000oOOO0o;Lcom/elfmcys/yesstevemodel/o0000OoOooO0oo0o0oooo0Oo;"
                    + "FLnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;ILcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V"))
    private void moreanimation$blanketVertices(@Coerce Object animatable, ResourceLocation texture,
                                               float yaw, float partialTick, PoseStack stack,
                                               MultiBufferSource buffers, int light, CallbackInfo ci) {
        YsmBlanketVertexSampler.prepare(animatable, stack, buffers);
    }
    @Inject(method = RENDER, at = @At("RETURN"), require = 0)
    private void moreanimation$blanketFinish(@Coerce Object animatable, ResourceLocation texture,
                                             float yaw, float partialTick, PoseStack stack,
                                             MultiBufferSource buffers, int light, CallbackInfo ci) {
        YsmBlanketVertexSampler.discard(animatable);
    }
}
