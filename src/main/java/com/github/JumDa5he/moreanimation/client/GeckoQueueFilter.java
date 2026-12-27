package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.ChannelPolicy.Role;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.hand.client.FlickFall;
import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.AnimationState;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationController;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.BoneAnimationQueue;

import static com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones.*;

/**
 * 槽位仅说明调用入口，片段、播放实例、实体和当前控制意图共同决定覆盖权。
 */
public final class GeckoQueueFilter {
    private GeckoQueueFilter() {
    }

    private static Role role(AnimationController<?> controller, EntityMaid maid, String body, String face) {
        if (!GeckoPlayback.owns(controller, maid)) return Role.OTHER;
        String clip = controller.getCurrentAnimation().animationName;
        return switch (controller.getName()) {
            case "parallel_7_controller" -> clip.equals(face) ? Role.FACE : Role.OTHER;
            case "main" -> Role.BASE;
            case "parallel_6_controller" -> clip.equals(body) ? Role.BODY : Role.OTHER;
            default -> Role.OTHER;
        };
    }

    public static void apply(AnimationController<?> controller, EntityMaid maid, GeckoMaidEntity<?> model, float partial) {
        if (controller.getBoneAnimationQueues().isEmpty()) return;
        String action = MaidAnimationData.activeAction(maid);
        String face = MaidAnimationData.effectiveExpression(maid);
        Role role = role(controller, maid, action, face);
        if (role == Role.BASE && "sit2".equals(action) && action.equals(controller.getCurrentAnimation().animationName)) {
            double tick = Math.max(0, maid.level().getGameTime() - MaidAnimationData.activeStart(maid) + partial);
            Sit2Height.apply(model.getAnimation("sit"), controller.getCurrentAnimation(), controller.getBoneAnimationQueues(),
                    tick, controller.getAnimationState() == AnimationState.TRANSITIONING);
        }
        // 角色基础姿势继续求值。只让当前片段接管自己写入的通道，例如嘴部位置不影响原有显隐缩放。
        var body = MaidAnimationData.isParallelAction(action) ? body(maid) : AnimationTracks.EMPTY;
        var expression = expression(maid);
        boolean absolute = role == Role.FACE || role == Role.BODY;
        boolean seatedFall = role == Role.BODY && "flick_fall".equals(action) && maid.isMaidInSittingPose();
        boolean sack = role == Role.FACE && "afraid".equals(face);
        boolean held = role == Role.FACE && MaidAnimationData.liftFaceActive(maid);
        float weight = sack ? MaidAnimationData.afraidFaceWeight(maid, partial) : 1;

        for (BoneAnimationQueue queue : controller.getBoneAnimationQueues()) {
            int written = (queue.rotationQueue().isEmpty() ? 0 : ROTATION)
                    | (queue.positionQueue().isEmpty() ? 0 : POSITION) | (queue.scaleQueue().isEmpty() ? 0 : SCALE);
            if (written == 0) continue;
            String bone = queue.topLevelSnapshot.bone.getName();
            int exclude = sack && !SackFaceOverlay.BONES.contains(bone)
                    || held && !SackFaceOverlay.heldFaceBone(maid, bone) ? ALL : 0;
            int keyed = role == Role.BODY ? body.channels(bone) : body.baseOverrides(bone);
            int facial = expression.channels(bone);
            int blocked = ChannelPolicy.keyed(role, written, channels(maid, bone), keyed, facial, exclude);
            if ((blocked & ROTATION) != 0) queue.rotationQueue().clear();
            if ((blocked & POSITION) != 0) queue.positionQueue().clear();
            if ((blocked & SCALE) != 0) queue.scaleQueue().clear();
            if (blocked == written) continue;
            if (seatedFall && "MAllbody".equalsIgnoreCase(bone) && (blocked & POSITION) == 0)
                FlickFall.fromSeat(model.getAnimation("sit"), queue);
            if (weight < 1) SackFaceOverlay.blendGecko(queue, weight);
            if (absolute) reset(queue, written & ~blocked);
        }
    }

    private static void reset(BoneAnimationQueue queue, int mask) {
        var snapshot = queue.topLevelSnapshot;
        var initial = snapshot.bone.getInitialSnapshot();
        if ((mask & ROTATION) != 0) {
            snapshot.rotationValueX = initial.rotationValueX;
            snapshot.rotationValueY = initial.rotationValueY;
            snapshot.rotationValueZ = initial.rotationValueZ;
            snapshot.cachedPointData.rotationValueX = 0;
            snapshot.cachedPointData.rotationValueY = 0;
            snapshot.cachedPointData.rotationValueZ = 0;
        }
        if ((mask & POSITION) != 0) {
            snapshot.positionOffsetX = initial.positionOffsetX;
            snapshot.positionOffsetY = initial.positionOffsetY;
            snapshot.positionOffsetZ = initial.positionOffsetZ;
        }
        if ((mask & SCALE) != 0) {
            snapshot.scaleValueX = initial.scaleValueX;
            snapshot.scaleValueY = initial.scaleValueY;
            snapshot.scaleValueZ = initial.scaleValueZ;
        }
    }
}
