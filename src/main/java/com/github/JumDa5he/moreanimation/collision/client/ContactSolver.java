package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.StandingHandPose;
import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.JumDa5he.moreanimation.collision.client.ContactPlan.Constraint;
import com.github.JumDa5he.moreanimation.collision.client.ContactPlan.Kind;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 求解接触点和手臂末端，并在写回后重新测量误差。每个模型独享工作向量。
 */
final class ContactSolver {
    private final ContactSpace space;
    private final AppendageIk appendageIk = new AppendageIk();
    private static final float MAX_JOINT_ANGLE = .55f, MAX_HEAD_SHIFT = .095f;
    private final TwoBoneStepIk triangle = new TwoBoneStepIk();
    final Matrix4f parentInverse = new Matrix4f();
    final Vector3f shoulder = new Vector3f(), elbow = new Vector3f(), wrist = new Vector3f(),
            wanted = new Vector3f(), axis = new Vector3f(), bend = new Vector3f(), jointGoal = new Vector3f();
    private final Matrix4f inverse = new Matrix4f();
    private final Vector3f end = new Vector3f(), goal = new Vector3f(), toward = new Vector3f(), origin = new Vector3f(), angles = new Vector3f();
    private final Quaternionf turn = new Quaternionf(), initial = new Quaternionf(), current = new Quaternionf();

    ContactSolver(ContactSpace space) {
        this.space = space;
    }

    /**
     * 只在参与接触的关节上做有限次修正，不延长四肢或移动实体。
     */
    void solve(PoseContactRig rig, ContactPlan plan, StandingHandPose handPose, long tick) {
        space.invalidate();
        for (int i = 0; i < plan.size(); i++) {
            var c = plan.get(i);
            if (!space.update(c.tip)) continue;
            if (c.kind == Kind.RELEASE) {
                fade(c);
                continue;
            }
            if (c.target != null) {
                if (!space.update(c.target)) continue;
                c.target.world.transformPosition(c.targetPoint, goal);
            } else goal.set(c.targetPoint);
            c.finalTarget.set(goal);
            c.tip.world.transformPosition(c.localTip, end);
            c.before = end.distance(goal);
            if (c.arm != null && goal.isFinite()) {
                c.arm.updatePoint(goal);
                c.usedWeight = c.weight;
            }
            if (!Float.isFinite(c.before) || c.before < .0001f) {
                c.after = c.before;
                if (c.arm != null) {
                    c.arm.upperDelta.identity();
                    c.arm.lowerDelta.identity();
                }
                continue;
            }
            c.usedWeight = c.weight;
            goal.lerp(end, 1 - c.weight);
            if (c.shift != null) shift(c);
            else {
                if (c.upper == null) continue;
                c.upper.pose.rotation(c.upperBefore);
                if (c.lower != null) c.lower.pose.rotation(c.lowerBefore);
                c.corrected = true;
                if (c.arm != null) solveArm(c, c.kind == Kind.HOLD, goal);
                else if (c.chain != null) {
                    c.corrected = c.chain.solve(rig, appendageIk, c.tip, c.localTip, goal);
                } else for (int pass = 0; pass < 3; pass++) {
                    if (c.lower != null) rotate(c, c.lower, c.lowerBefore);
                    rotate(c, c.upper, c.upperBefore);
                }
            }
            boolean valid = space.update(c.tip);
            if (valid) c.tip.world.transformPosition(c.localTip, end);
            c.after = valid ? end.distance(c.finalTarget) : Float.NaN;
            // 所有接触共用回退规则，非有限值或误差增大的解都不能留在共享模型上。
            if (!Float.isFinite(c.after) || c.after > c.before + .000001f) {
                c.restore();
                c.limited = true;
                c.after = c.before;
                space.invalidate();
            }
            if (c.arm != null) {
                c.upper.pose.rotation(angles);
                c.arm.rememberRotation(c.upperBefore, angles, c.arm.upperDelta);
                if (c.lower != null) {
                    c.lower.pose.rotation(angles);
                    c.arm.rememberRotation(c.lowerBefore, angles, c.arm.lowerDelta);
                }
            }
            if (c.after > c.before * (1 - c.weight) + .002f) c.limited = true;
        }
        // 两只手均落笔后重新只读两处端点，保留各自实际误差；肩和躯干不被回拉。
        if (handPose != null) {
            for (int i = 0; i < plan.size(); i++) {
                var c = plan.get(i);
                if (c.kind != Kind.HOLD || !space.update(c.tip)) continue;
                c.tip.world.transformPosition(c.localTip, end);
                if (c.arm != null && end.isFinite())
                    handPose.recordMaid(c.arm.left, space.entityOrigin.add(end.x, end.y, end.z), tick);
                c.after = end.distance(c.finalTarget);
                if (c.after > c.before * (1 - c.weight) + .002f) c.limited = true;
            }
        }
    }

    boolean readChain(Constraint c) {
        if (c.lower == null || !space.update(c.upper) || !space.update(c.lower) || !space.update(c.tip)) return false;
        parentInverse.set(c.upper.parent == null ? space.root : c.upper.parent.world).invert();
        c.upper.world.transformPosition(c.upper.pivot, shoulder);
        parentInverse.transformPosition(shoulder);
        c.lower.world.transformPosition(c.lower.pivot, elbow);
        parentInverse.transformPosition(elbow);
        c.tip.world.transformPosition(c.localTip, wrist);
        parentInverse.transformPosition(wrist);
        return shoulder.isFinite() && elbow.isFinite() && wrist.isFinite();
    }

    void solveArm(Constraint c, boolean traction, Vector3f goal) {
        solveArm(c, traction, goal, .46f, traction ? 2.97f : .70f, traction ? 2.14f : .95f);
    }

    /** 睡姿可能已经反向屈肘，允许手臂折回近肩处。仍用真实骨长和指定的肘部弯曲面。 */
    void tuck(Constraint c) {
        solveArm(c, true, c.arm.point, .32f, 3.12f, 3.12f);
    }

    private void solveArm(Constraint c, boolean traction, Vector3f goal, float minimum,
                          float upperLimit, float lowerLimit) {
        if (!readChain(c)) {
            // 完整腕点落在单段实物手臂的远端时，只允许真实肩轴有限转动。
            align(c, c.upper, c.upperBefore, c.tip, c.localTip, goal, traction ? 2.97f : MAX_JOINT_ANGLE);
            c.limited = true;
            return;
        }
        float upper = shoulder.distance(elbow), lower = elbow.distance(wrist);
        if (upper < .004f || lower < .004f) {
            align(c, c.upper, c.upperBefore, c.tip, c.localTip, goal, traction ? 2.97f : MAX_JOINT_ANGLE);
            c.limited = true;
            return;
        }
        float reach = upper + lower;
        c.arm.maxReach = reach;
        parentInverse.transformPosition(c.arm.point, wanted);
        float outside = Math.max(0, shoulder.distance(wanted) - reach);
        c.usedWeight = traction ? 1 : c.weight / (1 + 3 * outside / reach);
        wanted.lerp(wrist, 1 - c.usedWeight);
        if (traction) {
            axis.set(wanted).sub(shoulder);
            if (axis.lengthSquared() < 1.e-9f) axis.set(c.arm.pole);
            wanted.set(shoulder).add(axis.normalize(Math.max(minimum * reach, Math.min(.994f * reach, axis.length()))));
        }
        if (!triangle.solve(shoulder, wanted, upper, lower, c.arm.pole)) return;
        var parent = c.upper.parent == null ? space.root : c.upper.parent.world;
        parent.transformPosition(triangle.knee, jointGoal);
        align(c, c.upper, c.upperBefore, c.lower, c.lower.pivot, jointGoal, upperLimit);
        parent.transformPosition(triangle.ankle, jointGoal);
        align(c, c.lower, c.lowerBefore, c.tip, c.localTip, jointGoal, lowerLimit);
        if (outside > .0001f) c.limited = true;
    }

    private void fade(Constraint c) {
        c.corrected = true;
        c.upper.pose.rotation(c.upperBefore);
        fadeJoint(c.upper, c.upperBefore, c.arm.upperDelta, c.weight);
        if (c.lower != null) {
            c.lower.pose.rotation(c.lowerBefore);
            fadeJoint(c.lower, c.lowerBefore, c.arm.lowerDelta, c.weight);
        }
        space.invalidate();
    }

    private void fadeJoint(Node joint, Vector3f start, Quaternionf delta, float weight) {
        initial.rotationZYX(start.z, start.y, start.x);
        turn.identity().slerp(delta, weight).mul(initial);
        CollisionTailRig.eulerNear(turn, start, angles);
        if (angles.isFinite()) joint.pose.rotate(angles);
    }

    private void shift(Constraint c) {
        var n = c.shift;
        if (!space.update(n)) return;
        n.pose.position(c.positionBefore);
        if (c.tip != n || c.localTip.distanceSquared(n.pivot) > .001f) {
            // 仅消去上级身体倾斜带来的端点误差，耳骨和头发原有角度保持在输入层。
            n.pose.rotation(c.upperBefore);
            c.headTurn = true;
            c.corrected = true;
            rotate(c, n, c.upperBefore);
            space.update(c.tip);
            c.tip.world.transformPosition(c.localTip, end);
        }
        toward.set(goal).sub(end);
        float d = toward.length();
        if (d > MAX_HEAD_SHIFT) {
            c.limited = true;
            toward.mul(MAX_HEAD_SHIFT / d);
        }
        var parent = n.parent == null ? space.root : n.parent.world;
        inverse.set(parent).invert().transformDirection(toward);
        n.pose.offset(toward, angles);
        angles.add(c.positionBefore);
        if (angles.isFinite()) {
            n.pose.move(angles);
            c.corrected = true;
            space.invalidate(n);
        }
    }

    private void rotate(Constraint c, Node n, Vector3f start) {
        align(c, n, start, c.tip, c.localTip, goal, MAX_JOINT_ANGLE);
    }

    void align(Constraint c, Node n, Vector3f start, Node endpoint, Vector3f at, Vector3f target, float limit) {
        if (!space.update(endpoint) || !space.update(n)) return;
        n.world.transformPosition(n.pivot, origin);
        endpoint.world.transformPosition(at, end);
        inverse.set(n.parent == null ? space.root : n.parent.world).invert();
        inverse.transformDirection(end.sub(origin));
        inverse.transformDirection(toward.set(target).sub(origin));
        if (end.lengthSquared() < 1e-8f || toward.lengthSquared() < 1e-8f) return;
        end.normalize();
        toward.normalize();
        n.pose.rotation(angles);
        current.rotationZYX(angles.z, angles.y, angles.x);
        turn.rotationTo(end, toward).mul(current).normalize();
        initial.rotationZYX(start.z, start.y, start.x);
        float angle = 2 * (float) Math.acos(Math.min(1f, Math.abs(initial.dot(turn))));
        if (angle > limit) {
            turn.set(initial.slerp(turn, limit / angle));
            c.limited = true;
        }
        CollisionTailRig.eulerNear(turn, start, angles);
        if (angles.isFinite()) {
            n.pose.rotate(angles);
            space.invalidate(n);
        }
    }
}
