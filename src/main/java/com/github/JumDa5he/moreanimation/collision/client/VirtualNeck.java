package com.github.JumDa5he.moreanimation.collision.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Map;

/**
 * 本次基姿中从虚颈到头枢轴的小杆臂；矩阵均在模型空间，与玩家距离及镜头无关。
 */
final class VirtualNeck {
    private final ContactBones.Node head, chest;
    private final Vector3f center = new Vector3f(), pivot = new Vector3f(), local = new Vector3f();
    private final Matrix4f h = new Matrix4f(), c = new Matrix4f(), inverse = new Matrix4f();
    private final float radius, up;

    VirtualNeck(PoseContactRig contacts, BoneHitRig.Profile shape, String headName) {
        var nodes = contacts == null ? Map.<String, ContactBones.Node>of() : contacts.boundBones().nodes;
        head = nodes.get(headName);
        ContactBones.Node upper = null, candidate = null;
        if (shape == BoneHitRig.Profile.NATIVE) upper = nodes.get("body");
        else for (var n = head; n != null; n = n.parent) {
            if ("UpperBody".equals(n.name)) candidate = n;
            if ("UpperBody".equals(n.name) || "UpBody".equals(n.name) || "Chest".equals(n.name) || "Body".equals(n.name))
                upper = n;
        }
        chest = candidate == null ? upper : candidate;
        float scale = shape == BoneHitRig.Profile.NATIVE || head == null || upper == null ? 1 :
                Math.max(.55f, Math.min(1.6f, (head.pivot.y - upper.pivot.y) * 16 / 12));
        if (upper != null) center.set(upper.pivot).add(0, shape.chest.centerY() * scale / 16, 0);
        radius = shape.head.ry() * scale / 64;
        up = Math.signum(shape.head.centerY());
    }

    private boolean matrix(ContactBones.Node n, Matrix4f out, int depth) {
        if (n == null) {
            out.identity();
            return true;
        }
        if (depth > 64 || !matrix(n.parent, out, depth + 1) || !n.pose.childrenVisible()) return false;
        n.pose.append(out);
        return out.isFinite();
    }

    void pivotToHead(Vector3f out) {
        out.set(0, up * radius, 0);
        if (head == null || !matrix(head, h, 0) || Math.abs(h.determinant3x3()) < 1e-8f) return;
        if (chest != null && matrix(chest, c, 0)) {
            h.transformPosition(head.pivot, pivot);
            c.transformPosition(center, local).sub(pivot);
            inverse.set(h).invert().transformDirection(local);
            float length = local.length();
            if (length > 1e-6f && Float.isFinite(length)) out.set(local).mul(-Math.min(1, radius / length));
        }
        h.transformDirection(out);
    }
}
