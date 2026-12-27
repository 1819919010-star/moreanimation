package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.groom.GroomingGeometry.Bone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 复用索引时仍然读取当帧姿态，模型结构变化则重新求解。
 */
final class GroomingRigCheck {
    private static final class Joint implements Bone, ILocationBone {
        final String name;
        String parent;
        final float pivot;
        float yaw = .17f;
        int geometryQueries;
        int rotations;

        Joint(String name, String parent, float pivot) {
            this.name = name;
            this.parent = parent;
            this.pivot = pivot;
        }

        public String name() {
            return name;
        }

        public String parent() {
            return parent;
        }

        public ILocationBone pose() {
            return this;
        }

        public boolean visible() {
            return true;
        }

        public boolean childrenVisible() {
            return true;
        }

        public boolean hasGeometry() {
            return true;
        }

        public List<Vector3f[]> cubes() {
            geometryQueries++;
            return List.of();
        }

        public float[] snapshot() {
            return new float[]{yaw};
        }

        public void apply(float[] values) {
            yaw = values[0];
        }

        public Vector3f bind() {
            return new Vector3f();
        }

        public void rotation(Vector3f value) {
            yaw = value.y;
        }

        public float getRotationX() {
            rotations++;
            return -.1f;
        }

        public float getRotationY() {
            return yaw;
        }

        public float getRotationZ() {
            return .15f;
        }

        public float getPositionX() {
            return -.3f;
        }

        public float getPositionY() {
            return .2f;
        }

        public float getPositionZ() {
            return .1f;
        }

        public float getScaleX() {
            return 1.2f;
        }

        public float getScaleY() {
            return .9f;
        }

        public float getScaleZ() {
            return 1;
        }

        public float getPivotX() {
            return pivot;
        }

        public float getPivotY() {
            return 12;
        }

        public float getPivotZ() {
            return -.25f;
        }
    }

    static void run() {
        Map<String, Bone> bones = new LinkedHashMap<>();
        add(bones, "UpperBody", "");
        var head = add(bones, "Head", "UpperBody");
        add(bones, "Ear", "Head");
        add(bones, "Left_ear", "Ear");
        add(bones, "Tip", "Left_ear");
        add(bones, "Tail", "UpperBody");
        add(bones, "Tail2", "Tail");
        add(bones, "Tail8", "UpperBody");
        add(bones, "Tail9", "Tail8");
        add(bones, "Tail10000", "UpperBody");
        add(bones, "ShippoA", "UpperBody");
        var rig = new GroomingRig(bones);
        require(rig.matches(bones) && rig.tails.groups().size() == 4, "尾链合并或别名覆盖");
        require("Left_ear".equals(rig.parts.get("Tip").driver()), "耳尖没有继承耳朵的驱动骨");
        require("Tail8".equals(rig.parts.get("Tail9").binding().tailId()), "多尾交叉");
        require(rig.parts.get("Tail10000").movable(), "单段尾巴无法弯曲");

        var root = new Matrix4f().translate(.3f, -.4f, 2).rotateY(.37f);
        var stage = new GroomingTransforms(bones, root);
        for (var bone : bones.values()) {
            stage.at(bone);
            stage.parent(bone);
        }
        for (var bone : bones.values()) {
            var joint = (Joint) bone;
            require(joint.rotations == 1 && joint.geometryQueries == 0, "重复求值或重复展开网格");
            require(stage.at(bone).equals(GroomingGeometry.matrix(bone, bones, root, true), 1e-6f), "当前矩阵不一致");
            require(stage.parent(bone).equals(GroomingGeometry.matrix(bone, bones, root, false), 1e-6f), "父矩阵不一致");
        }
        head.yaw += .4f;
        require(rig.matches(bones), "旋转导致静态索引失效");
        var next = new GroomingTransforms(bones, root);
        require(!stage.at(head).equals(next.at(head), .001f), "跨阶段复用了旧姿态");
        head.parent = "Tip";
        require(!rig.matches(bones), "换骨未失效");
        var malformed = new GroomingTransforms(bones, root);
        require(malformed.at(head).isFinite() && malformed.at(bones.get("Tail9")).isFinite(), "异常父链影响正常骨骼");
    }

    private static Joint add(Map<String, Bone> bones, String name, String parent) {
        var joint = new Joint(name, parent, bones.size());
        bones.put(name, joint);
        return joint;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
