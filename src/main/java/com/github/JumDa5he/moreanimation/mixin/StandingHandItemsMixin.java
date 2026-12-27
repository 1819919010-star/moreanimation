package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.StandingHandClient;
import com.github.JumDa5he.moreanimation.hand.client.HandRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class StandingHandItemsMixin {
    @Inject(method = "renderItem", at = @At("HEAD"), cancellable = true)
    private void moreanimation$heldItem(LivingEntity entity, ItemStack stack, ItemDisplayContext context,
                                        boolean left, PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (context != ItemDisplayContext.THIRD_PERSON_LEFT_HAND && context != ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)
            return;
        if (StandingHandClient.active(entity.getUUID()) || HandRenderer.held(entity, stack, left, pose, buffers, light))
            ci.cancel();
    }
}
