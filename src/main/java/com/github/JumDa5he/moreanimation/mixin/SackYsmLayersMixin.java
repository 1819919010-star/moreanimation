package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sack.client.SackRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static com.github.JumDa5he.moreanimation.compat.ysm.YsmSignatures.*;

@Pseudo
@Mixin(targets = RENDERER, remap = false)
public abstract class SackYsmLayersMixin {
    @Inject(method = DRAW_LAYERS, at = @At("HEAD"), cancellable = true)
    private void moreanimation$sackAttachmentPass(CallbackInfo ci) {
        if (SackRender.active()) ci.cancel();
    }
}
