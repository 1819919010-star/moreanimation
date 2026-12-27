package com.github.JumDa5he.moreanimation.collision.client;

import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 把可复用模型当前的骨骼数值留在所属女仆的槽内。模型绘制后会还原，也可能立即被下一只女仆复用。
 * 只在命中检测、抓点跟随和调试实际访问时展开矩阵，同一份快照的每个上游骨只计算一次。
 */
final class BoneHitPose {
    final BoneHitPose parent;
    private final BoneHitRig.Transform source;
    private Matrix4f matrix;
    private Quaternionf extra;
    private float x, y, z, rx, ry, rz, sx, sy, sz, px, py, pz;
    private boolean ready;
    boolean visible, children;

    BoneHitPose(BoneHitPose parent, BoneHitRig.Transform source) {
        this.parent = parent;
        this.source = source;
    }

    void capture() {
        ready = false;
        if (parent != null && !parent.children) {
            visible = children = false;
            return;
        }
        source.capture(this);
    }

    void location(ILocationBone bone, boolean meshVisible, boolean childrenVisible) {
        visible = meshVisible;
        children = childrenVisible;
        if (!visible && !children) return;
        px = bone.getPivotX() / 16;
        py = bone.getPivotY() / 16;
        pz = bone.getPivotZ() / 16;
        x = px - bone.getPositionX() / 16;
        y = py + bone.getPositionY() / 16;
        z = pz + bone.getPositionZ() / 16;
        rx = bone.getRotationX();
        ry = bone.getRotationY();
        rz = bone.getRotationZ();
        sx = bone.getScaleX();
        sy = bone.getScaleY();
        sz = bone.getScaleZ();
    }

    void bedrock(BedrockPart bone) {
        visible = children = bone.visible;
        if (!visible) return;
        x = bone.x / 16 + bone.offsetX;
        y = bone.y / 16 + bone.offsetY;
        z = bone.z / 16 + bone.offsetZ;
        rx = bone.xRot;
        ry = bone.yRot;
        rz = bone.zRot;
        sx = bone.xScale;
        sy = bone.yScale;
        sz = bone.zScale;
        if (extra == null) extra = new Quaternionf();
        extra.set(bone.additionalQuaternion);
    }

    Vector3f offsetInParent(Matrix4f root, Vector3f delta, Matrix4f inverse) {
        var basis = parent == null ? root : parent.matrix(root);
        // 原生 BedrockPart 的 X 直接加到父矩阵，Gecko 与 YSM 的位移则沿反向 X 轴。
        return inverse.set(basis).invert().transformDirection(delta).mul(extra == null ? -16 : 16, 16, 16);
    }

    Matrix4f matrix(Matrix4f root) {
        if (!ready) {
            if (matrix == null) matrix = new Matrix4f();
            matrix.set(parent == null ? root : parent.matrix(root));
            if (x != 0 || y != 0 || z != 0) matrix.translate(x, y, z);
            if (rx != 0 || ry != 0 || rz != 0) matrix.rotateZYX(rz, ry, rx);
            if (extra != null && (extra.x != 0 || extra.y != 0 || extra.z != 0 || extra.w != 1))
                matrix.rotate(extra);
            if (sx != 1 || sy != 1 || sz != 1) matrix.scale(sx, sy, sz);
            if (extra == null && (px != 0 || py != 0 || pz != 0)) matrix.translate(-px, -py, -pz);
            ready = true;
        }
        return matrix;
    }
}
