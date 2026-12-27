package com.github.JumDa5he.moreanimation.collision.client;

import org.joml.Vector3f;

import java.util.Arrays;

/**
 * 在同一坐标系中做定长前后迭代。根部固定，最后一段是关节到手指实际按住的材质点。
 */
final class ChainProjection {
    private static final float EPSILON = .0001f;
    final Vector3f[] joints;
    final float[] lengths;
    private final Vector3f origin = new Vector3f();
    private final Vector3f target = new Vector3f();
    private final Vector3f axis = new Vector3f();

    ChainProjection(int capacity) {
        joints = new Vector3f[capacity + 1];
        Arrays.setAll(joints, i -> new Vector3f());
        lengths = new float[capacity];
    }

    boolean solve(int count, Vector3f wanted, float reachFactor) {
        if (count < 1 || count > lengths.length || !(reachFactor > 0 && reachFactor <= 1)) return false;
        float total = 0;
        for (int i = 0; i < count; i++) {
            lengths[i] = joints[i + 1].distance(joints[i]);
            total += lengths[i];
        }
        if (!Float.isFinite(total) || total < .015f || total > 4) return false;
        origin.set(joints[0]);
        target.set(wanted).sub(origin);
        if (!target.isFinite() || target.lengthSquared() < 1.e-8f) return false;
        float reach = total * reachFactor;
        if (target.lengthSquared() > reach * reach) target.normalize(reach);
        target.add(origin);
        for (int pass = 0; pass < 5; pass++) {
            joints[count].set(target);
            for (int i = count - 1; i >= 0; i--) project(joints[i], joints[i + 1], lengths[i]);
            joints[0].set(origin);
            for (int i = 0; i < count; i++) project(joints[i + 1], joints[i], lengths[i]);
            if (joints[count].distanceSquared(target) < 1.e-8f) break;
        }
        return joints[count].isFinite();
    }

    private void project(Vector3f point, Vector3f fixed, float length) {
        if (length < EPSILON) {
            point.set(fixed);
            return;
        }
        axis.set(point).sub(fixed);
        if (axis.lengthSquared() < 1.e-10f) axis.set(0, 1, 0);
        point.set(fixed).add(axis.normalize(length));
    }
}
