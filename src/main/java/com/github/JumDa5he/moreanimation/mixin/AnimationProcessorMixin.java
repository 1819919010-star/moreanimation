package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.GeckoForm;
import com.github.JumDa5he.moreanimation.client.GeckoQueueFilter;
import com.github.JumDa5he.moreanimation.client.InteractionBoneSnapshot;
import com.github.JumDa5he.moreanimation.client.LeanLookGaze;
import com.github.JumDa5he.moreanimation.client.MaidRenderTarget;
import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.event.predicate.AnimationEvent;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.molang.context.AnimationContext;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.AnimationProcessor;
import org.joml.Vector2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.WeakHashMap;

@Mixin(value = AnimationProcessor.class, remap = false)
@SuppressWarnings({"rawtypes", "unchecked"})
public abstract class AnimationProcessorMixin {
    @Unique
    private final WeakHashMap<AnimationContext<?>, Vector2f> moreanimation$gazes = new WeakHashMap<>();

    @Inject(method = "tickAnimation", at = @At("HEAD"))
    private void moreanimation$before(double seekTime, AnimationEvent event, AnimationContext context,
                                      CallbackInfoReturnable<Boolean> cir) {
        EntityMaid maid = MaidRenderTarget.resolve(event.getAnimatableEntity());
        if (maid == null || !(event.getAnimatableEntity() instanceof GeckoMaidEntity<?> model)) return;
        GeckoForm.restore(model.getCurrentModel());
        ProtectedExpressionBones.gecko(maid, model);
        var data = context.data();
        var gaze = LeanLookGaze.correct(maid, data.netHeadYaw, data.headPitch, event.getPartialTick());
        if (gaze != null) {
            moreanimation$gazes.put(context, new Vector2f(data.netHeadYaw, data.headPitch));
            data.netHeadYaw = gaze.x;
            data.headPitch = gaze.y;
        }
    }

    @Inject(method = "tickAnimation", at = @At("RETURN"))
    private void moreanimation$after(double seekTime, AnimationEvent event, AnimationContext context,
                                     CallbackInfoReturnable<Boolean> cir) {
        var gaze = moreanimation$gazes.remove(context);
        if (gaze != null) {
            context.data().netHeadYaw = gaze.x;
            context.data().headPitch = gaze.y;
        }
        EntityMaid maid = MaidRenderTarget.resolve(event.getAnimatableEntity());
        if (maid == null || !(event.getAnimatableEntity() instanceof GeckoMaidEntity<?> model)) return;
        InteractionBoneSnapshot.capture(maid, model.getCurrentModel());
    }

    // 在原生队列生成后、插值前裁决，不接管其他模组对控制器调用的重定向。
    @Inject(method = "tickAnimation", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/controller/AnimationController;process(DLcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/event/predicate/AnimationEvent;Lcom/github/tartaricacid/touhoulittlemaid/molang/runtime/ExpressionEvaluator;Ljava/util/List;ZZZ)V"))
    private void moreanimation$filter(double seekTime, AnimationEvent event, AnimationContext context,
                                      CallbackInfoReturnable<Boolean> cir) {
        EntityMaid maid = MaidRenderTarget.resolve(event.getAnimatableEntity());
        if (maid == null || !(event.getAnimatableEntity() instanceof GeckoMaidEntity<?> model)) return;
        var controller = event.getController();
        GeckoQueueFilter.apply(controller, maid, model, event.getPartialTick());
    }
}
