package com.github.JumDa5he.moreanimation.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static com.github.JumDa5he.moreanimation.compat.ysm.YsmSignatures.*;

@Pseudo
@Mixin(targets = GAZE, remap = false)
public abstract class YsmLeanGazeMixin {
    @Inject(method = GAZE_CTOR, at = @At("RETURN"))
    private void moreanimation$leanGaze(Object actual, @Coerce Object animatable, @Coerce Object event, @Coerce Object data, CallbackInfo ci) {
        com.github.JumDa5he.moreanimation.compat.ysm.YsmLeanGaze.apply(actual, animatable, data);
    }
}
