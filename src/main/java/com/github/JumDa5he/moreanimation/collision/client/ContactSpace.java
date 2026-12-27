package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * 接触计算共享的坐标系。每次写入姿态后递增版本，同一次读取复用父链矩阵。
 */
final class ContactSpace {
    final Matrix4f root = new Matrix4f();
    Vec3 entityOrigin;
    private long stamp = 1;

    void invalidate() {
        stamp++;
    }

    /** 单关节写入只影响从该关节开始的子树。跨帧、批量写入和外部渲染仍整体失效。 */
    void invalidate(Node changed) {
        changed.invalidate(stamp);
    }

    boolean visible(Node node) {
        return update(node) && node.pose.visible();
    }

    boolean update(Node node) {
        return update(node, 0);
    }

    private boolean update(Node node, int depth) {
        if (node == null || depth > 64) return false;
        if (node.stamp == stamp) return node.shown;
        boolean visible = node.parent == null || update(node.parent, depth + 1) && node.parent.pose.childrenVisible();
        node.world.set(node.parent == null ? root : node.parent.world);
        node.pose.append(node.world);
        node.stamp = stamp;
        float det = node.world.determinant3x3();
        node.shown = visible && Float.isFinite(det) && Math.abs(det) > 1e-8f;
        return node.shown;
    }

    static boolean under(Node child, Node ancestor) {
        if (ancestor == null) return false;
        for (int d = 0; child != null && d < 64; d++, child = child.parent) if (child == ancestor) return true;
        return false;
    }

    static boolean protectedRotation(EntityMaid maid, Node node) {
        return node != null && (ProtectedExpressionBones.channels(maid, node.name) & ProtectedExpressionBones.ROTATION) != 0;
    }

}
