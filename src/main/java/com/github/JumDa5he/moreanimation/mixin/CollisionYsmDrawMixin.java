package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.ysm.YsmAnimationBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static com.github.JumDa5he.moreanimation.compat.ysm.YsmSignatures.*;

@Pseudo
@Mixin(targets = MODEL, remap = false)
public abstract class CollisionYsmDrawMixin {
    @Inject(method = DRAW_ARRAY, at = @At("RETURN"), cancellable = true)
    private void moreanimation$maskSackGeometry(CallbackInfoReturnable<float[]> ci) {
        float[] original = ci.getReturnValue();
        float[] visible = com.github.JumDa5he.moreanimation.collision.client.SackYsmMask.drawArray(this, original);
        if (visible != original) ci.setReturnValue(visible);
    }

    /**
     * 内层绘制向 YSM 取原生数组时复读；只为已标记的一次碰撞诊断执行。
     */
    @Inject(method = DRAW_ARRAY, at = @At("HEAD"))
    private void moreanimation$checkCollisionDraw(CallbackInfoReturnable<float[]> ci) {
        YsmAnimationBridge.collisionBeforeDraw(this);
    }
}
