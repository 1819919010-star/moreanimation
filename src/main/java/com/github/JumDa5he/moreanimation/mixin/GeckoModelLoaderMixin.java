package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.GeckoClipLibrary;
import com.github.tartaricacid.touhoulittlemaid.client.resource.GeckoModelLoader;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.file.AnimationFile;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GeckoModelLoader.class, remap = false)
public abstract class GeckoModelLoaderMixin {
    @Inject(method = "reload", at = @At("HEAD"))
    private static void moreanimation$clearAnimationCache(CallbackInfo ci) {
        GeckoClipLibrary.reload();
    }

    @Inject(method = "registerMaidAnimations", at = @At("HEAD"))
    private static void moreanimation$mergeAnimations(ResourceLocation id, AnimationFile file, CallbackInfo ci) {
        GeckoClipLibrary.merge(id, file);
    }
}
