package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.ysm.YsmAnimationBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.elfmcys.yesstevemodel.OOOO0O0O000O000000oOOO0o", remap = false)
public abstract class CollisionYsmDrawMixin {
    @Inject(method="Oo0Oo0o00O00Oo0OOoOOoooo()[F",at=@At("RETURN"),cancellable=true)
    private void moreanimation$maskSackGeometry(CallbackInfoReturnable<float[]> ci) {
        float[] original=ci.getReturnValue();
        float[] visible=com.github.JumDa5he.moreanimation.collision.client.SackYsmMask.drawArray(this,original);
        if(visible!=original) ci.setReturnValue(visible);
    }

    /** 内层绘制向 YSM 取原生数组时复读；只为已标记的一次碰撞诊断执行。 */
    @Inject(method = "Oo0Oo0o00O00Oo0OOoOOoooo()[F", at = @At("HEAD"))
    private void moreanimation$checkCollisionDraw(CallbackInfoReturnable<float[]> ci) {
        YsmAnimationBridge.collisionBeforeDraw(this);
    }
}
