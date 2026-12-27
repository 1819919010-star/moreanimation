package com.github.JumDa5he.moreanimation.collision.client;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Objects;

/** 每个女仆模型的每只手各持有一份。会话退出即丢弃目标，只有上一帧的角度补偿可短暂消退。 */
final class EndEffectorConstraint {
    enum Target { TAIL_CONTACT, PLAYER_HAND, BRUSH_CONTACT, CUSTOM_TARGET }
    private static final float FADE_TICKS = 3f;
    final boolean left;
    Target type;
    private Object session;
    private long start;
    boolean touched;
    final Vector3f point = new Vector3f();
    final Vector3f pole = new Vector3f();
    final Quaternionf upperDelta = new Quaternionf(), lowerDelta = new Quaternionf();
    private final Quaternionf base = new Quaternionf();
    float positionWeight, maxReach;
    private double released = Double.NEGATIVE_INFINITY;

    EndEffectorConstraint(boolean left) { this.left = left; }

    void bind(Target target, Object source, long serial, float weight) {
        if (type != target || !Objects.equals(source, session) || serial != start) {
            pole.zero();
            upperDelta.identity();
            lowerDelta.identity();
        }
        type = target;
        session = source;
        start = serial;
        touched = true;
        positionWeight = weight;
        released = Double.NEGATIVE_INFINITY;
    }

    void updatePoint(Vector3f target) { point.set(target); }

    void release(double time) {
        if (type == null) return;
        type = null;
        session = null;
        point.zero();
        pole.zero();
        maxReach = positionWeight = 0;
        released = time;
    }

    float remaining(double time) {
        return (float)Math.max(0, Math.min(1, 1 - (time - released) / FADE_TICKS));
    }

    void forget() {
        release(0);
        released = Double.NEGATIVE_INFINITY;
        upperDelta.identity();
        lowerDelta.identity();
    }

    void rememberRotation(Vector3f entry, Vector3f result, Quaternionf delta) {
        base.rotationZYX(entry.z, entry.y, entry.x).invert();
        delta.rotationZYX(result.z, result.y, result.x).mul(base).normalize();
    }

    /** 以当前肩父空间表示弯肘方向，身体和角色转向时参考平面会随之转动。 */
    void samplePole(Vector3f shoulder, Vector3f elbow, Vector3f wrist, Vector3f axis, Vector3f bend) {
        axis.set(wrist).sub(shoulder);
        if (axis.lengthSquared() < 1e-9f) return;
        axis.normalize();
        bend.set(elbow).sub(shoulder);
        float length = bend.length();
        bend.fma(-bend.dot(axis), axis);
        if (bend.lengthSquared() > Math.max(1e-9f, length * length * .0025f)) {
            bend.normalize();
            if (pole.lengthSquared() > .5f && bend.dot(pole) < 0) bend.negate();
            pole.set(bend);
        } else if (pole.lengthSquared() < .5f) {
            pole.set(left ? 1 : -1, 0, -.35f).normalize();
        }
    }
}
