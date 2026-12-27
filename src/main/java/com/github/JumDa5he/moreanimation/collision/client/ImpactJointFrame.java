package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay.Joint;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 单关节本次绘制的基姿、受力和回滚记录，不依赖具体模型的坐标访问方式。
 */
final class ImpactJointFrame {
    private final Joint joint;
    private final float[] before = new float[9], written = new float[9];
    private final Quaternionf parent = new Quaternionf(), base = new Quaternionf(), impact = new Quaternionf(), local = new Quaternionf();
    private final Vector3f original = new Vector3f(), angles = new Vector3f(), shift = new Vector3f();
    private int changed;
    private boolean valid;

    ImpactJointFrame(Joint joint) {
        this.joint = joint;
    }

    boolean valid() {
        return valid;
    }

    boolean changed() {
        return changed != 0;
    }

    float original(int component) {
        return before[component];
    }

    float arcLength() {
        return shift.length() * 16 * unit(joint.positionWeight());
    }

    void rememberFinal() {
        for (int axis = 0; axis < 6; axis++) {
            if ((changed & (1 << axis)) != 0) written[axis] = joint.read(axis);
        }
    }

    void capture() {
        changed = 0;
        valid = joint.visible();
        for (int i = 0; i < before.length; i++) {
            before[i] = joint.read(i);
            valid &= Float.isFinite(before[i]);
        }
        valid &= Math.abs(before[6] * before[7] * before[8]) > 1e-7f;
        if (!valid) return;
        joint.parentRotation(parent);
        valid = parent.isFinite() && parent.lengthSquared() > 1e-8f;
        if (!valid) return;
        parent.normalize();
        original.set(before[0], before[5], before[1]);
        base.rotationZYX(original.z, original.y, original.x);
    }

    private void submit(int axis, float value) {
        if (!valid || !Float.isFinite(value) || (value == before[axis] && (changed & (1 << axis)) == 0)) return;
        changed |= 1 << axis;
        written[axis] = value;
        joint.write(axis, value);
    }

    static float unit(float weight) {
        return Float.isFinite(weight) ? Math.min(1, Math.max(0, weight)) : 0;
    }

    void rotate(float pitch, float roll, boolean modelSpace) {
        rotate(pitch, 0, roll, modelSpace);
    }

    void rotate(float pitch, float yaw, float roll, boolean modelSpace) {
        float w = unit(joint.rotationWeight());
        if (!valid || w == 0 || (pitch == 0 && yaw == 0 && roll == 0)) return;
        impact.rotationZYX(w * roll, w * yaw, w * pitch);
        if (modelSpace) {
            parent.conjugate(local).mul(impact).mul(parent).mul(base);
        } else {
            base.mul(impact, local);
        }
        CollisionTailRig.eulerNear(local.normalize(), original, angles);
        submit(0, angles.x);
        submit(5, angles.y);
        submit(1, angles.z);
    }

    /**
     * 在此前各层已经写出的姿态上复合转动，重新读取已被颈或躯干改变的父坐标系。
     */
    void articulation(Quaternionf total, float share) {
        joint.parentRotation(parent);
        parent.normalize();
        original.set(joint.read(Joint.RX), joint.read(Joint.RY), joint.read(Joint.RZ));
        base.rotationZYX(original.z, original.y, original.x);
        impact.identity().slerp(total, share * unit(joint.rotationWeight()));
        parent.conjugate(local).mul(impact).mul(parent).mul(base);
        CollisionTailRig.eulerNear(local.normalize(), original, angles);
        submit(Joint.RX, angles.x);
        submit(Joint.RY, angles.y);
        submit(Joint.RZ, angles.z);
    }

    void arc(Quaternionf total, float share, Vector3f pivotToHead) {
        joint.parentRotation(parent);
        parent.normalize();
        impact.identity().slerp(total, share);
        impact.transform(pivotToHead, shift).sub(pivotToHead);
        parent.transformInverse(shift);
        float scale = 16 * unit(joint.positionWeight());
        submit(Joint.X, joint.read(Joint.X) + shift.x * scale * (joint.nativeAxes() ? 1 : -1));
        submit(Joint.Y, joint.read(Joint.Y) + shift.y * scale);
        submit(Joint.Z, joint.read(Joint.Z) + shift.z * scale);
    }

    void measureArticulation(Vector3f out) {
        impact.rotationZYX(joint.read(Joint.RZ), joint.read(Joint.RY), joint.read(Joint.RX));
        base.conjugate(local);
        BoneAngles.zyx(impact.mul(local), out);
    }

    void turnInParent(Vector3f axis, float radians) {
        float angle = radians * unit(joint.rotationWeight());
        if (!valid || angle == 0) return;
        impact.rotationAxis(angle, axis).mul(base, local);
        CollisionTailRig.eulerNear(local.normalize(), original, angles);
        submit(Joint.RX, angles.x);
        submit(Joint.RY, angles.y);
        submit(Joint.RZ, angles.z);
    }

    void shiftInParent(Vector3f pixels) {
        move(pixels.x, pixels.y, pixels.z, false);
    }

    void move(float x, float y, float z, boolean modelSpace) {
        if (!valid) return;
        shift.set(x, y, z).mul(unit(joint.positionWeight()));
        if (modelSpace) parent.transformInverse(shift);
        submit(2, before[2] + shift.x);
        submit(3, before[3] + shift.y);
        submit(4, before[4] + shift.z);
    }

    float delta(int axis) {
        return (changed & (1 << axis)) != 0 ? joint.read(axis) - before[axis] : 0;
    }

    boolean overwritten() {
        for (int i = 0; i < written.length; i++) {
            if ((changed & (1 << i)) == 0) continue;
            float actual = joint.read(i);
            if (!Float.isFinite(actual) || Math.abs(actual - written[i]) > .00001f) return true;
        }
        return false;
    }

    boolean restore(boolean verify) {
        boolean restored = true;
        for (int axis = 0; axis < before.length; axis++) {
            if ((changed & (1 << axis)) != 0) joint.write(axis, before[axis]);
        }
        if (verify) {
            for (int axis = 0; axis < 6; axis++) {
                if ((changed & (1 << axis)) != 0 && Float.floatToIntBits(joint.read(axis)) != Float.floatToIntBits(before[axis])) {
                    restored = false;
                }
            }
        }
        changed = 0;
        return restored;
    }
}
