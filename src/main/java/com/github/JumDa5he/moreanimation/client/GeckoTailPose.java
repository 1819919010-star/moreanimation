package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.ysm.TailStepTracks;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.AnimationProcessor;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 同一条尾链每次绘制只插值一次。松手回弹也按原始姿态叠加，避免在低帧率控制器上逐帧累积。
 */
final class GeckoTailPose {
    private GeckoTailPose() {
    }

    static void height(AnimationProcessor<?> processor, EntityMaid maid, List<GeckoBoneValues> saved) {
        String action = MaidAnimationData.activeAction(maid);
        if (action == null || action.isEmpty()) return;
        var clip = ActionCatalog.CLIPS.get(action);
        if (clip == null || clip.source() != ActionCatalog.Source.TAIL_ACTIONS) return;
        var leg = processor.getBone("RightLeg");
        if (leg == null) leg = processor.getBone("LeftLeg");
        if (leg == null) return;
        var root = processor.getBone("MAllbody");
        if (root == null) root = processor.getBone("MAllBody");
        if (root == null) return;
        float height = TailStepTracks.height(action, root.getPositionY(), leg.getPivotY());
        if (height == root.getPositionY()) return;
        saved.add(new GeckoBoneValues(root, ProtectedExpressionBones.POSITION));
        root.setPositionY(height);
    }

    static void step(AnimationProcessor<?> processor, EntityMaid maid, AnimatedGeoModel model, float partial,
                     List<GeckoBoneValues> saved) {
        if (TailStepClient.selected(maid) == null) return;
        TailStepTracks.apply(maid, GeckoTailAnchors.layout(model), partial, (name, offset, x, y, z) -> {
            var bone = processor.getBone(name);
            if (bone == null) return;
            saved.add(new GeckoBoneValues(bone, 1 << (offset / 3)));
            if (offset == 0) {
                var initial = bone.getInitialSnapshot();
                bone.setRotationX(initial.rotationValueX + x);
                bone.setRotationY(initial.rotationValueY + y);
                bone.setRotationZ(initial.rotationValueZ + z);
            } else if (offset == 3) {
                bone.setPositionX(x);
                bone.setPositionY(y);
                bone.setPositionZ(z);
            } else {
                bone.setScaleX(x);
                bone.setScaleY(y);
                bone.setScaleZ(z);
            }
        });
    }

    static void apply(AnimationProcessor<?> processor, int id, AnimatedGeoModel model, List<GeckoBoneValues> saved) {
        boolean exclusive = TailInteractionState.isInteractionActive(id);
        if (!exclusive && !TailInteractionState.hasPose(id)) return;
        Map<String, TailInteractionState.PoseSnapshot> poses = new HashMap<>();
        for (var entry : GeckoTailAnchors.layout(model).bindings().entrySet()) {
            var bone = processor.getBone(entry.getKey());
            if (bone == null) continue;
            var binding = entry.getValue();
            String tail = binding.tailId();
            boolean reset = exclusive && TailInteractionState.ownsTailForCollision(id, tail);
            if (!poses.containsKey(tail)) poses.put(tail, TailInteractionState.poseFor(id, tail));
            var pose = poses.get(tail);
            if (pose == null && !reset) continue;
            saved.add(new GeckoBoneValues(bone, ProtectedExpressionBones.ROTATION));
            if (reset) {
                var initial = bone.getInitialSnapshot();
                bone.setRotationX(initial.rotationValueX);
                bone.setRotationY(initial.rotationValueY);
                bone.setRotationZ(initial.rotationValueZ);
            }
            if (pose == null) continue;
            float yaw = pose.yawForSegment(binding.segment());
            bone.setRotationX(bone.getRotationX() - pose.pitchForSegment(binding.segment()));
            bone.setRotationY(bone.getRotationY() - yaw);
            bone.setRotationZ(bone.getRotationZ() - yaw * .08f);
        }
    }
}
