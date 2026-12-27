package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(EntityRenderDispatcher.class)
abstract class EffectEntityDispatcherMixin {
    @WrapMethod(method = "render")
    private void moreanimation$dispatch(Entity entity, double x, double y, double z, float yaw, float partial,
                                        PoseStack stack, MultiBufferSource buffers, int light, Operation<Void> original) {
        EffectRenderContext.dispatch(entity, () -> original.call(entity, x, y, z, yaw, partial, stack, buffers, light));
    }
}
