package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.model.provider.data.EntityModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GeckoMaidEntity.class)
public abstract class GeckoMaidEntityMixin {
    @Inject(method = "updateHead", at = @At("HEAD"), cancellable = true, remap = false)
    private void moreanimation$keepBowHeadExclusive(EntityModelData data, AnimatedGeoModel currentModel,
                                                    boolean update, CallbackInfo ci) {
        var entity = com.github.JumDa5he.moreanimation.client.ActualMaid.from(this);
        if (entity == null) return;
        if (com.github.JumDa5he.moreanimation.compat.event.LeanLookEvent.isPlaying(entity) || com.github.JumDa5he.moreanimation.groom.GroomingSession.posed(entity)) {
            ci.cancel();
            return;
        }
        String action = MaidAnimationData.activeAction(entity);
        var body = ActionCatalog.CLIPS.get(action);
        boolean bodyLook = "beg2".equals(action) || ActionCatalog.seatedBase(action)
                || ActionCatalog.HAIR_STRUGGLE.equals(action) || ActionCatalog.fearHug(action)
                || body != null && body.source() == ActionCatalog.Source.TAIL_ACTIONS && ActionCatalog.has(action, ActionCatalog.Trait.SEATED)
                || com.github.JumDa5he.moreanimation.compat.event.MaidAmbientReactionEvent.isReaction(action)
                || "thunder_curl_sleep".equals(action)
                || com.github.JumDa5he.moreanimation.compat.animation.KneelRetchActions.isAction(action);
        var model = (GeckoMaidEntity<?>) (Object) this;
        if (currentModel.head() != null && (bodyLook && ProtectedExpressionBones.rotatesHead(model, action, currentModel.head().getName())
                || ProtectedExpressionBones.expressionRotatesHead(entity, currentModel.head().getName()))) {
            // 有头部关键帧时，禁止动画处理之后再次叠加看向玩家的旋转。
            ci.cancel();
            return;
        }
        if ((MaidAnimationData.isActive(entity, "maid_bow")
                || com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent.controlsFaceBody(entity)
                || com.github.JumDa5he.moreanimation.compat.animation.StandingHandAnimations.ACTIONS.contains(MaidAnimationData.activeAction(entity)))) {
            ci.cancel();
        }
    }

}
