package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.ChannelPolicy.Role;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.hand.client.FlickFall;
import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.AnimationState;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationController;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.AnimationPoint;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.BoneAnimationQueue;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.molang.context.AnimationContext;
import com.github.tartaricacid.touhoulittlemaid.molang.runtime.ExpressionEvaluator;
import org.joml.Vector3f;

import java.util.Locale;
import java.util.Set;

import static com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones.*;

/**
 * 槽位仅说明调用入口，片段、播放实例、实体和当前控制意图共同决定覆盖权。
 */
public final class GeckoQueueFilter {
    private static final Set<String> ROOTS = Set.of("root", "mroot", "allbody", "mallbody");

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
        if (role == Role.BODY && controller.getAnimationState() == AnimationState.TRANSITIONING
                && (ActionCatalog.has(action, ActionCatalog.Trait.TAIL_STEP)
                || ActionCatalog.has(action, ActionCatalog.Trait.FLICK_REACTION) || ActionCatalog.fearHug(action))) {
            double age = maid.level().getGameTime() - MaidAnimationData.activeStart(maid) + (double) partial;
            GeckoTimeline.resumeInstant(controller, age, MaidAnimationData.isLoopingAction(maid, action));
        }
        boolean seat = ActionCatalog.seatedBase(action);
        if (role == Role.BODY && seat) {
            double tick = Math.max(0, maid.level().getGameTime() - MaidAnimationData.activeStart(maid) + partial);
            var sit = GeckoPlayback.resolve(model, "sit");
            var base = AnimationTracks.of(sit);
            for (var queue : controller.getBoneAnimationQueues()) {
                String name = queue.topLevelSnapshot.bone.getName();
                if (ROOTS.contains(name.toLowerCase(Locale.ROOT)) && (base.channels(name) & POSITION) == 0)
                    preserveSeatHeight(queue);
            }
            Sit2Height.apply(sit, controller.getCurrentAnimation(), controller.getBoneAnimationQueues(),
                    tick, controller.getAnimationState() == AnimationState.TRANSITIONING);
        }
        // 角色基础姿势继续求值。只让当前片段接管自己写入的通道，例如嘴部位置不影响原有显隐缩放。
        var body = MaidAnimationData.isParallelAction(action) ? body(maid) : AnimationTracks.EMPTY;
        var expression = expression(maid);
        boolean absolute = role == Role.FACE || role == Role.BODY;
        boolean falling = "flick_fall".equals(action);
        boolean seatedFall = falling && maid.isMaidInSittingPose();
        boolean seatedLegs = seatedFall || action != null && !action.isEmpty() && maid.isMaidInSittingPose()
                && ActionCatalog.has(action, ActionCatalog.Trait.TAIL_STEP);
        float fold = seatedFall ? FlickFall.fold((maid.level().getGameTime() - MaidAnimationData.activeStart(maid) + partial) / 20.0) : 1;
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
            if (seatedFall && role != Role.BODY && ("Root".equals(bone) || "MRoot".equals(bone)))
                keyed = body.channels(bone);
            if (seat && role != Role.BODY && role != Role.FACE)
                keyed &= "main".equals(controller.getName()) ? 0 : ROTATION;
            int facial = expression.channels(bone);
            int blocked = ChannelPolicy.keyed(role, written, channels(maid, bone), keyed, facial, exclude);
            if ((blocked & ROTATION) != 0) queue.rotationQueue().clear();
            if ((blocked & POSITION) != 0) queue.positionQueue().clear();
            if ((blocked & SCALE) != 0) queue.scaleQueue().clear();
            if (blocked == written) continue;
            if (seatedFall && role == Role.BODY && fold < 1 && FlickFall.leg(bone))
                FlickFall.legRotation(GeckoPlayback.resolve(model, "sit"), queue, bone, fold);
            // 迷你骨架的 Leg 是双腿共同的父骨。其他酒狐的同名骨在兽形分支，不能清除。
            if (seatedLegs && role != Role.BODY && "Leg".equals(bone) && model.getCurrentModel() != null) {
                var leg = model.getCurrentModel().bones().get("RightLeg");
                if (leg != null && leg.geoBone().parent() != null && "Leg".equals(leg.geoBone().parent().name()))
                    FlickFall.unfold(queue, fold);
            }
            if (falling && role == Role.BODY && "MAllbody".equalsIgnoreCase(bone) && (blocked & POSITION) == 0
                    && model.getCurrentModel() != null) {
                var bones = model.getCurrentModel().bones();
                var leg = bones.get("RightLeg");
                if (leg == null) leg = bones.get("LeftLeg");
                FlickFall.gecko(maid.isMaidInSittingPose() ? GeckoPlayback.resolve(model, "sit") : null,
                        queue, leg == null ? 0 : leg.getPivotY());
            }
            if (weight < 1) SackFaceOverlay.blendGecko(queue, weight);
            if (absolute) reset(queue, written & ~blocked & (seat && role == Role.BODY ? ROTATION : ALL));
        }
    }

    // 部分模型的普通坐姿没有该根骨的位移，保留基础 Y，横向与前后仍由当前坐姿计算。
    private static void preserveSeatHeight(BoneAnimationQueue queue) {
        float seatY = queue.topLevelSnapshot.positionOffsetY;
        AnimationPoint original = queue.positionQueue().poll();
        if (original == null) return;
        queue.positionQueue().addFirst(new AnimationPoint(0, 0, null) {
            @Override
            public Vector3f getLerpPoint(ExpressionEvaluator<AnimationContext<?>> evaluator) {
                Vector3f position = new Vector3f(original.getLerpPoint(evaluator));
                position.y = seatY;
                return position;
            }
        });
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
