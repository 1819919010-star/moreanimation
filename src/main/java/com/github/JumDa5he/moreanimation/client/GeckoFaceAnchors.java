package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.render.BoneGeometry;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.*;

public final class GeckoFaceAnchors {
    private record Bone(AnimatedGeoBone bone, Matrix4f matrix) {
    }

    public static void capture(int id, AnimatedGeoModel model, PoseStack original) {
        if (!EffectRenderContext.mainMaid(id) || !FaceInteractionState.wantsAnchors(id) || model == null) return;
        Map<String, Bone> bones = new HashMap<>();
        PoseStack stack = new PoseStack();
        stack.last().pose().set(original.last().pose());
        for (var bone : model.topLevelBones()) visit(bone, stack, bones);
        Bone head = bones.get("head");
        if (head == null) head = bones.get("mhead");
        if (head == null) head = bones.get("allhead");
        if (head == null) head = bones.get("head2");
        if (head == null) {
            FaceHitProjection.clear();
            return;
        }
        Matrix4f headPivot = new Matrix4f(head.matrix).translate(head.bone.getPivotX() / 16f, head.bone.getPivotY() / 16f, head.bone.getPivotZ() / 16f);
        float halfWidth = .25f, halfHeight = .25f;
        var mesh = head.bone.geoBone().cubes();
        if (mesh.getCubeCount() > 0) {
            Vector3f min = new Vector3f(), max = new Vector3f();
            BoneGeometry.bounds(mesh, min, max);
            halfWidth = Math.max(.04f, (max.x - min.x) / 2);
            halfHeight = Math.max(.04f, (max.y - min.y) / 2);
            headPivot.set(head.matrix).translate((min.x + max.x) / 2, min.y, (min.z + max.z) / 2);
        }
        Map<String, Vector3f> anchors = new HashMap<>();
        var ordered = new ArrayList<>(bones.entrySet());
        ordered.sort(Comparator.comparingInt(e -> FaceHitProjection.eyePriority(e.getKey())));
        for (var entry : ordered) {
            String role = FaceHitProjection.role(entry.getKey());
            if (role.isEmpty() || role.equals("head")) continue;
            Bone b = entry.getValue();
            var parent = b.bone.geoBone();
            boolean belongs = false;
            while (parent != null) {
                if (parent == head.bone.geoBone()) {
                    belongs = true;
                    break;
                }
                parent = parent.parent();
            }
            if (!belongs) continue;

            if (role.endsWith("Ear")) {
                var ancestor = b.bone.geoBone().parent();
                boolean segment = false;
                while (ancestor != null && ancestor != head.bone.geoBone()) {
                    if (role.equals(FaceHitProjection.role(ancestor.name()))) {
                        segment = true;
                        break;
                    }
                    ancestor = ancestor.parent();
                }
                if (segment) continue;
            }
            Vector3f p = new Vector3f(b.bone.getPivotX() / 16f, b.bone.getPivotY() / 16f, b.bone.getPivotZ() / 16f);
            var cubes = b.bone.geoBone().cubes();
            boolean eye = role.endsWith("Eye");
            if (eye && cubes.getCubeCount() == 0) continue;
            if (role.endsWith("Ear")) anchors.putIfAbsent(role + "Root", b.matrix.transformPosition(new Vector3f(p)));
            if (cubes.getCubeCount() > 0) {
                p.zero();
                for (int i = 0; i < cubes.getCubeCount(); i++)
                    p.add(new Vector3f(cubes.position(i)).fma(.5f, cubes.dx(i)).fma(.5f, cubes.dy(i)).fma(.5f, cubes.dz(i)));
                p.div(cubes.getCubeCount());
                if (eye) {
                    Vector3f min = new Vector3f(), max = new Vector3f();
                    BoneGeometry.bounds(cubes, min, max);
                    p.set((min.x + max.x) * .5f, (min.y + max.y) * .5f, min.z);
                }
            }
            anchors.putIfAbsent(role, b.matrix.transformPosition(p));
        }
        FaceHitProjection.capture(id, headPivot, halfWidth, halfHeight, anchors);
    }

    private static void visit(AnimatedGeoBone b, PoseStack stack, Map<String, Bone> bones) {
        float scale = b.getScaleX() * b.getScaleY() * b.getScaleZ();
        if (!Float.isFinite(scale) || Math.abs(scale) < 1.e-8f) return;
        if ("FOX".equalsIgnoreCase(b.getName()) || "SMAllfox".equalsIgnoreCase(b.getName())) return;
        stack.pushPose();
        RenderUtils.prepMatrixForBone(stack, b);
        String name = FaceHitProjection.normalized(b.getName());
        // 只保存本次命中会用到的头、眼和耳，不能让隐藏的狐形或纯附层替代人形命中点。
        if (!b.isHidden() && !b.cubesAreHidden() && (name.equals("head2") || !FaceHitProjection.role(name).isEmpty()))
            bones.putIfAbsent(name, new Bone(b, new Matrix4f(stack.last().pose())));
        if (!b.childBonesAreHiddenToo()) for (var child : b.children()) visit(child, stack, bones);
        stack.popPose();
    }
}
