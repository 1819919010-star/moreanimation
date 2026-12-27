package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay.Joint;
import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay.Rig;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import org.joml.Quaternionf;

import java.util.Map;

/**
 * 原生模型的枢轴及同级躯干随动关系只在此处绑定。
 */
final class BedrockImpactBinding {
    private BedrockImpactBinding() {
    }

    static Rig bind(Map<String, BedrockPart> bones) {
        var torso = bones.get("body");
        if (below(bones.get("legLeft"), torso) || below(bones.get("legRight"), torso)) torso = null;
        return new Rig(nativeJoint("body", torso), nativeJoint("head", bones.get("head")),
                nativeJoint("armLeft", bones.get("armLeft")), nativeJoint("armRight", bones.get("armRight")))
                .withNeck(nativeNeck(bones)).withTails(CollisionTailRig.bedrock(bones)).withContacts(PoseContactRig.bedrock(bones)).withNativeLegs();
    }

    private static Joint nativeNeck(Map<String, BedrockPart> bones) {
        var head = bones.get("head");
        for (var part = head == null ? null : head.parent; part != null; part = part.parent)
            for (var e : bones.entrySet())
                if (e.getValue() == part && e.getKey().equalsIgnoreCase("neck"))
                    return nativeJoint(e.getKey(), part);
        return null;
    }

    private static boolean below(BedrockPart child, BedrockPart parent) {
        for (; child != null; child = child.parent) if (child == parent) return true;
        return false;
    }

    private static Joint nativeJoint(String name, BedrockPart part) {
        return part == null ? null : new NativeJoint(name, part);
    }

    private static final class NativeJoint extends Joint {
        final BedrockPart part;

        NativeJoint(String name, BedrockPart part) {
            super(name);
            this.part = part;
        }

        @Override
        protected void parentRotation(Quaternionf out) {
            nativeParent(part.parent, out);
        }

        @Override
        protected boolean nativeAxes() {
            return true;
        }

        @Override
        protected boolean sharesNativePivot(Joint torso) {
            return torso instanceof NativeJoint other && part.parent == other.part.parent;
        }

        @Override
        protected boolean visible() {
            return part.visible;
        }

        private static void nativeParent(BedrockPart p, Quaternionf q) {
            if (p == null) {
                q.identity();
                return;
            }
            nativeParent(p.parent, q);
            q.rotateZYX(p.zRot, p.yRot, p.xRot).mul(p.additionalQuaternion);
        }

        @Override
        protected float read(int axis) {
            return switch (axis) {
                case 0 -> part.xRot;
                case 1 -> part.zRot;
                case 2 -> part.x;
                case 3 -> part.y;
                case 4 -> part.z;
                case 5 -> part.yRot;
                case 6 -> part.xScale;
                case 7 -> part.yScale;
                default -> part.zScale;
            };
        }

        @Override
        protected void write(int axis, float v) {
            switch (axis) {
                case 0 -> part.xRot = v;
                case 1 -> part.zRot = v;
                case 2 -> part.x = v;
                case 3 -> part.y = v;
                case 4 -> part.z = v;
                case 5 -> part.yRot = v;
                default -> throw new IllegalArgumentException();
            }
        }
    }
}
