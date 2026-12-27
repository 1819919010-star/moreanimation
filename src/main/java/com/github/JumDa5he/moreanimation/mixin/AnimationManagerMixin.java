package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.GeckoPlayback;
import com.github.JumDa5he.moreanimation.client.MaidRenderTarget;
import com.github.JumDa5he.moreanimation.client.TailInteractionState;
import com.github.JumDa5he.moreanimation.compat.animation.BodyPlayback;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.tartaricacid.touhoulittlemaid.client.animation.gecko.AnimationManager;
import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.PlayState;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.event.predicate.AnimationEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.ILoopType.EDefaultLoopTypes.LOOP;
import static com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.ILoopType.EDefaultLoopTypes.PLAY_ONCE;

/**
 * 只消费同步姿态。未命中当前槽位、未找到目标片段时让本体继续求值。
 */
@Mixin(value = AnimationManager.class, priority = 1100)
public class AnimationManagerMixin {
    @Inject(method = "predicateParallel", at = @At("HEAD"), remap = false, cancellable = true)
    private void moreanimation$parallel(AnimationEvent<GeckoMaidEntity<?>> event, String slot,
                                        CallbackInfoReturnable<PlayState> result) {
        EntityMaid maid = MaidRenderTarget.resolve(event.getAnimatableEntity());
        if (maid == null) return;
        switch (slot) {
            case "parallel6" -> {
                var frame = BodyPlayback.current(maid);
                if (frame == null || !MaidAnimationData.isParallelAction(frame.action()) || TailInteractionState.isInteractionActive(maid.getId())) {
                    GeckoPlayback.release(event.getController());
                } else if (GeckoPlayback.body(event, maid, frame)) result.setReturnValue(PlayState.CONTINUE);
            }
            case "parallel7" -> {
                String id = MaidAnimationData.effectiveExpression(maid);
                if ("afraid".equals(id) && MaidSackState.of(maid).active() && !MaidSackState.of(maid).open()) {
                    GeckoPlayback.release(event.getController());
                    result.setReturnValue(PlayState.STOP);
                    return;
                }
                boolean once = MaidAnimationData.isOneShotExpression(id);
                long start = once ? MaidAnimationData.expressionStart(maid) : GeckoPlayback.LOCAL_TIME;
                if (GeckoPlayback.play(event, maid, id, start, once ? PLAY_ONCE : LOOP, once, false)) {
                    result.setReturnValue(PlayState.CONTINUE);
                }
            }
        }
    }

    @Inject(method = "predicateMain", at = @At("HEAD"), remap = false, cancellable = true)
    private void moreanimation$main(AnimationEvent<GeckoMaidEntity<?>> event, CallbackInfoReturnable<PlayState> result) {
        EntityMaid maid = MaidRenderTarget.resolve(event.getAnimatableEntity());
        if (maid == null) return;
        if (TailInteractionState.isInteractionActive(maid.getId())) {
            String base = TailInteractionState.usesSittingBase(maid.getId()) ? "sit" : "idle";
            if (GeckoPlayback.play(event, maid, base, GeckoPlayback.LOCAL_TIME, LOOP, false, true))
                result.setReturnValue(PlayState.CONTINUE);
            return;
        }
        var frame = BodyPlayback.current(maid);
        if (frame != null && !MaidAnimationData.isParallelAction(frame.action())) {
            if (GeckoPlayback.body(event, maid, frame)) result.setReturnValue(PlayState.CONTINUE);
        } else if (InteractionAnimationGuard.protectedMaid(maid)) {
            String base = maid.isMaidInSittingPose() ? "sit" : maid.getDeltaMovement().horizontalDistanceSqr() > .0001 ? "walk" : "idle";
            if (GeckoPlayback.play(event, maid, base, GeckoPlayback.LOCAL_TIME, LOOP, false, false))
                result.setReturnValue(PlayState.CONTINUE);
        } else GeckoPlayback.release(event.getController());
    }

    @Inject(method = "predicateMisc", at = @At("HEAD"), remap = false, cancellable = true)
    private void moreanimation$misc(AnimationEvent<GeckoMaidEntity<?>> event, CallbackInfoReturnable<PlayState> result) {
        EntityMaid maid = MaidRenderTarget.resolve(event.getAnimatableEntity());
        if (maid == null) return;
        if (maid.isSleeping() || GroomingSession.posed(maid) || InteractionAnimationGuard.protectedMaid(maid)) {
            GeckoPlayback.release(event.getController());
            result.setReturnValue(PlayState.STOP);
            return;
        }
        boolean tail = maid.getPersistentData().getBoolean("moreanimation_tailCut");
        boolean head = maid.getPersistentData().getBoolean("moreanimation_headCut");
        if ((tail || head) && !MaidAnimationData.isActive(maid)) {
            String clip = tail && head ? "dismember_both" : tail ? "dismember_tail" : "dismember_head";
            if (GeckoPlayback.play(event, maid, clip, GeckoPlayback.LOCAL_TIME, LOOP, false, false))
                result.setReturnValue(PlayState.CONTINUE);
        } else GeckoPlayback.release(event.getController());
    }
}
