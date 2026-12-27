package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay.Joint;
import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay.Rig;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import org.joml.Quaternionf;

import java.util.ArrayList;

/**
 * 以当前皮肤的真实父子关系绑定关节，缺骨时保留其他可用分支。
 */
final class GeckoImpactBinding {
    private GeckoImpactBinding() {
    }

    static Rig bind(AnimatedGeoModel model) {
        var bones = model.bones();
        var torso = bones.get("UpBody");
        if (torso == null) torso = bones.get("UpperBody");
        if (torso == null) torso = bones.get("Body");
        if (!below(model.head(), torso) || below(bones.get("LeftLeg"), torso) || below(bones.get("RightLeg"), torso))
            torso = null;
        var upper = torso;
        var head = model.head();
        var left = model.leftArm();
        var right = model.rightArm();
        return new Rig(geckoJoint(model, upper), geckoJoint(model, head), geckoJoint(model, left), geckoJoint(model, right))
                .withNeck(geckoJoint(model, geckoNeck(model, head)))
                .withArms(geckoJoint(model, child(bones.get("LeftForeArm"), left)), geckoJoint(model, child(bones.get("LeftHand"), bones.get("LeftForeArm"))),
                        geckoJoint(model, child(bones.get("RightForeArm"), right)), geckoJoint(model, child(bones.get("RightHand"), bones.get("RightForeArm"))))
                .withTails(CollisionTailRig.gecko(model)).withLegs(CollisionLegRig.gecko(model)).withContacts(PoseContactRig.gecko(model));
    }

    private static AnimatedGeoBone geckoNeck(AnimatedGeoModel model, AnimatedGeoBone head) {
        AnimatedGeoBone fallback = null;
        for (var p = head == null ? null : head.geoBone().parent(); p != null; p = p.parent()) {
            var candidate = model.bones().get(p.name());
            if (candidate == null) continue;
            if (p.name().equalsIgnoreCase("neck")) return candidate;
            float height = head.getPivotY() - candidate.getPivotY();
            if (fallback == null && p.name().equals("AllHead") && height > .1f && height < 4) fallback = candidate;
        }
        return fallback;
    }

    private static AnimatedGeoBone child(AnimatedGeoBone joint, AnimatedGeoBone parent) {
        return joint != parent && below(joint, parent) ? joint : null;
    }

    private static boolean below(AnimatedGeoBone child, AnimatedGeoBone parent) {
        if (child == null || parent == null) return false;
        for (var bone = child.geoBone(); bone != null; bone = bone.parent()) if (bone == parent.geoBone()) return true;
        return false;
    }

    private static Joint geckoJoint(AnimatedGeoModel model, AnimatedGeoBone bone) {
        if (bone == null) return null;
        var parents = new ArrayList<AnimatedGeoBone>();
        for (var p = bone.geoBone().parent(); p != null; p = p.parent()) {
            var bound = model.bones().get(p.name());
            if (bound == null) break;
            parents.add(bound);
        }
        return new Joint(bone.getName(), parents.isEmpty() ? "" : parents.get(0).getName()) {
            @Override
            protected boolean visible() {
                return !bone.childBonesAreHiddenToo();
            }

            @Override
            protected void parentRotation(Quaternionf q) {
                q.identity();
                for (int i = parents.size() - 1; i >= 0; i--) {
                    var p = parents.get(i);
                    q.rotateZYX(p.getRotationZ(), p.getRotationY(), p.getRotationX());
                }
            }

            @Override
            protected float read(int axis) {
                return switch (axis) {
                    case 0 -> bone.getRotationX();
                    case 1 -> bone.getRotationZ();
                    case 2 -> bone.getPositionX();
                    case 3 -> bone.getPositionY();
                    case 4 -> bone.getPositionZ();
                    case 5 -> bone.getRotationY();
                    case 6 -> bone.getScaleX();
                    case 7 -> bone.getScaleY();
                    default -> bone.getScaleZ();
                };
            }

            @Override
            protected void write(int axis, float v) {
                switch (axis) {
                    case 0 -> bone.setRotationX(v);
                    case 1 -> bone.setRotationZ(v);
                    case 2 -> bone.setPositionX(v);
                    case 3 -> bone.setPositionY(v);
                    case 4 -> bone.setPositionZ(v);
                    case 5 -> bone.setRotationY(v);
                    default -> throw new IllegalArgumentException();
                }
            }
        };
    }
}
