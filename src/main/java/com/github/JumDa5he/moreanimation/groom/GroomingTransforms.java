package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.client.render.BoneGeometry;
import com.github.JumDa5he.moreanimation.groom.GroomingGeometry.Bone;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 一个不变姿态内按需计算父矩阵。施加尾部约束或刷动后，下一阶段重新采样。
 */
final class GroomingTransforms {
    private final Map<String, Bone> bones;
    private final Matrix4f root;
    private final Map<String, Matrix4f> cache = new HashMap<>();
    private final ArrayDeque<Bone> chain = new ArrayDeque<>();
    private final Set<String> visited = new HashSet<>();

    GroomingTransforms(Map<String, Bone> bones, Matrix4f root) {
        this.bones = bones;
        this.root = new Matrix4f(root);
    }

    Matrix4f parent(Bone bone) {
        return at(bones.get(bone.parent()));
    }

    /**
     * 返回本轮共享的矩阵，只允许读或传入独立目标，不在结果上调用原地求逆。
     */
    Matrix4f at(Bone bone) {
        if (bone == null) return root;
        Matrix4f value = cache.get(bone.name());
        if (value != null) return value;

        Bone cursor = bone;
        while (cursor != null) {
            value = cache.get(cursor.name());
            if (value != null) break;
            if (!visited.add(cursor.name())) {
                // 异常模型的成环链按单骨独立求值，防止遍历起点影响其他骨骼。
                chain.clear();
                visited.clear();
                return GroomingGeometry.matrix(bone, bones, root, true);
            }
            chain.push(cursor);
            cursor = bones.get(cursor.parent());
        }
        visited.clear();
        if (value == null) value = root;
        while (!chain.isEmpty()) {
            var ancestor = chain.pop();
            value = new Matrix4f(value);
            BoneGeometry.append(value, ancestor.pose());
            cache.put(ancestor.name(), value);
        }
        return value;
    }
}
