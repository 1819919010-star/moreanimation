package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sack.client.SackRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="com.elfmcys.yesstevemodel.O00OOo0oo0O000OOooOOooOo",remap=false)
public abstract class SackYsmLayersMixin {
    @Inject(method="Oo0Oo0o00O00Oo0OOoOOoooo(Lcom/elfmcys/yesstevemodel/Ooo0OOOOOoooo0oo00OoO0oO;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILcom/elfmcys/yesstevemodel/OO00O0o0OooOOOo00OO00o00;Lcom/elfmcys/yesstevemodel/O00OoOOOOoOOOO0OOOoO0ooO;)V",at=@At("HEAD"),cancellable=true)
    private void moreanimation$sackAttachmentPass(CallbackInfo ci) {
        if(SackRender.active()) ci.cancel();
    }
}
