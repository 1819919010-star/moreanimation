package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.ActualMaid;
import com.github.JumDa5he.moreanimation.client.GeckoForm;
import com.github.JumDa5he.moreanimation.client.GeckoQueueFilter;
import com.github.JumDa5he.moreanimation.client.InteractionBoneSnapshot;
import com.github.JumDa5he.moreanimation.client.LeanLookGaze;
import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.event.predicate.AnimationEvent;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.molang.context.AnimationContext;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.AnimationProcessor;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AnimationProcessor.class, remap = false)
@SuppressWarnings({"rawtypes", "unchecked"})
public abstract class AnimationProcessorMixin {
    // 凝视数据属于本体的求值上下文，重入或其他控制器异常时也要交还原值。
    @WrapMethod(method = "tickAnimation", remap = false)
    private boolean moreanimation$pose(double seekTime, AnimationEvent event, AnimationContext context,
                                       Operation<Boolean> original) {
        EntityMaid maid = ActualMaid.from(event.getAnimatableEntity());
        if (maid == null || !(event.getAnimatableEntity() instanceof GeckoMaidEntity<?> model))
            return original.call(seekTime, event, context);
        GeckoForm.restore(model.getCurrentModel());
        ProtectedExpressionBones.gecko(maid, model);
        var data = context.data();
        float yaw = data.netHeadYaw;
        float pitch = data.headPitch;
        var gaze = LeanLookGaze.correct(maid, yaw, pitch, event.getPartialTick());
        if (gaze != null) {
            data.netHeadYaw = gaze.x;
            data.headPitch = gaze.y;
        }
        try {
            boolean updated = original.call(seekTime, event, context);
            InteractionBoneSnapshot.capture(maid, model.getCurrentModel());
            return updated;
        } finally {
            if (gaze != null) {
                data.netHeadYaw = yaw;
                data.headPitch = pitch;
            }
        }
    }

    // 在原生队列生成后、插值前裁决，不接管其他模组对控制器调用的重定向。
    @Inject(method = "tickAnimation", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/controller/AnimationController;process(DLcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/event/predicate/AnimationEvent;Lcom/github/tartaricacid/touhoulittlemaid/molang/runtime/ExpressionEvaluator;Ljava/util/List;ZZZ)V"))
    private void moreanimation$filter(double seekTime, AnimationEvent event, AnimationContext context,
                                      CallbackInfoReturnable<Boolean> cir) {
        EntityMaid maid = ActualMaid.from(event.getAnimatableEntity());
        if (maid == null || !(event.getAnimatableEntity() instanceof GeckoMaidEntity<?> model)) return;
        var controller = event.getController();
        GeckoQueueFilter.apply(controller, maid, model, event.getPartialTick());
    }
}
