package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.JumDa5he.moreanimation.collision.client.ContactPlan.Constraint;
import com.github.JumDa5he.moreanimation.collision.client.PoseContactRig.Arm;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketRenderConfig;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketReach;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketSupport.Hands;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 沿本帧真实被沿选掌心目标；只在当前模型绘制期间覆盖肩肘，保留睡姿的根、躯干、手腕与表情。 */
final class BlanketContact {
    private final Constraint left, right;
    private final Vector3f point = new Vector3f(), angles = new Vector3f();
    private final Quaternionf base = new Quaternionf(), solved = new Quaternionf();

    BlanketContact(Arm left, Arm right) {
        this.left = bind(left, true);
        this.right = bind(right, false);
    }

    private static Constraint bind(Arm arm, boolean left) {
        if (arm == null) return null;
        var c = new Constraint();
        c.arm = new EndEffectorConstraint(left);
        c.upper = arm.upper();
        c.lower = arm.lower();
        c.tip = arm.hand();
        c.localTip.set(arm.palm());
        c.weight = 1;
        return c;
    }

    void restore() {
        if (left != null) left.restore();
        if (right != null) right.restore();
    }

    private Vec3 shoulder(ContactSpace space, Hands hands, Constraint c) {
        if (c == null || !space.update(c.upper) || !space.update(c.tip)) return null;
        c.upper.world.transformPosition(c.upper.pivot, point);
        if (!point.isFinite()) return null;
        return hands.bed().local(space.entityOrigin.add(point.x, point.y, point.z));
    }

    void solve(ContactSpace space, ContactSolver solver, Hands hands) {
        space.invalidate();
        var a = shoulder(space, hands, left);
        var b = shoulder(space, hands, right);
        var reach = hands.reach();
        if (!reach.ready()) {
            reach.select(hands.base(), measure(space, hands, left, a), measure(space, hands, right, b));
        }
        if (a != null && Double.isFinite(reach.grip(true))) pull(space, solver, hands, left, a, reach.grip(true));
        if (b != null && Double.isFinite(reach.grip(false))) pull(space, solver, hands, right, b, reach.grip(false));
    }

    private BlanketReach.Arm measure(ContactSpace space, Hands hands, Constraint c, Vec3 shoulder) {
        if (shoulder == null) return null;
        c.tip.world.transformPosition(c.localTip, point);
        if (!point.isFinite()) return null;
        var palm = hands.bed().local(space.entityOrigin.add(point.x, point.y, point.z));
        c.upper.world.transformPosition(c.upper.pivot, c.targetPoint);
        c.before = point.distance(c.targetPoint);
        if (c.lower != null && space.update(c.lower)) {
            c.lower.world.transformPosition(c.lower.pivot, c.positionBefore);
            c.before = c.targetPoint.distance(c.positionBefore) + point.distance(c.positionBefore);
        }
        return new BlanketReach.Arm(shoulder, palm, c.before, c.lower == null);
    }

    /** 单段方块手臂与被沿的交点从外向内求，手掌拉到颈前时顺着被沿移向外侧。 */
    private static double rigid(Hands hands, Vec3 shoulder, double length, double side, double rise) {
        double outside = Math.min(.71, Math.abs(side > 0 ? hands.mesh().xMin() + hands.mesh().columns()
                * hands.mesh().step() : hands.mesh().xMin()) - .005);
        double result = outside, error = Double.POSITIVE_INFINITY;
        double last = 0;
        for (int i = 0; i <= 24; i++) {
            double x = outside - (outside - .10) * i / 24;
            var edge = hands.edge(x * side);
            double delta = shoulder.distanceTo(edge.add(0, rise, 0)) - length;
            if (i > 0 && delta * last <= 0 && Math.abs(last - delta) > 1e-8)
                return side * (x + (outside - .10) / 24 * delta / (delta - last));
            if (Math.abs(delta) < error) {
                result = x;
                error = Math.abs(delta);
            }
            last = delta;
        }
        return side * result;
    }

    private void pull(ContactSpace space, ContactSolver solver, Hands hands, Constraint c, Vec3 shoulder, double x) {
        double side = Math.copySign(1, x);
        var tuck = hands.tuck();
        // 从脸颊两侧往外推，逐渐回到原抓点，避开头部正中和耳朵。
        if (tuck.inside() && c.lower != null) {
            double cheek = Math.max(.24, Math.min(.36, hands.base().opening().rx() + .032));
            x += side * Math.max(0, cheek - Math.abs(x)) * (1 - tuck.progress());
        }
        double rise = tuck.inside() ? -.132 - (1 - tuck.pinch()) * .04 : .014 + (1 - tuck.pinch()) * .075;
        if (c.lower == null) {
            c.tip.world.transformPosition(c.localTip, point);
            var palm = hands.bed().local(space.entityOrigin.add(point.x, point.y, point.z));
            x = rigid(hands, shoulder, palm.distanceTo(shoulder), side, rise);
        }
        var palmTarget = hands.contact(x, c == left, shoulder, rise);
        if (tuck.inside() && c.lower != null) {
            // 布边掠过头发时有陡坎，托布的手沿肩前平顺收回，不跟着高度场骤降。
            // 松开手指时托布高度保持不变，收手由整条手臂的权重接管，避免掌心回落到肩关节附近。
            double bottom = shoulder.y + .108 - .025 * tuck.progress();
            double y = Math.max(bottom, Math.min(palmTarget.y, shoulder.y + .21));
            palmTarget = new Vec3(palmTarget.x, y, palmTarget.z);
        }
        var target = hands.bed().world(palmTarget).subtract(space.entityOrigin);
        if (target.lengthSqr() > 16) return;
        c.arm.point.set((float) target.x, (float) target.y, (float) target.z);
        var facing = hands.bed().facing();
        int fx = facing.getStepX(), fz = facing.getStepZ();
        // 肘尖向外、略偏床尾，弯曲的手臂不会垂到床板里。
        c.arm.pole.set((float) (-side * fz - .55 * fx), -.13f, (float) (side * fx - .55 * fz));
        solver.parentInverse.set(c.upper.parent == null ? space.root : c.upper.parent.world).invert()
                .transformDirection(c.arm.pole);
        if (!c.arm.point.isFinite() || !c.arm.pole.isFinite()) return;
        c.upper.pose.rotation(c.upperBefore);
        if (c.lower != null) c.lower.pose.rotation(c.lowerBefore);
        c.corrected = true;
        solver.tuck(c);
        float weight = (float) tuck.reach();
        if (weight < 1) {
            blend(c.upper, c.upperBefore, weight);
            if (c.lower != null) blend(c.lower, c.lowerBefore, weight);
            space.invalidate(c.upper);
        }
        if (BlanketRenderConfig.DEBUG.get() && space.update(c.tip)) {
            c.tip.world.transformPosition(c.localTip, c.finalTarget);
            c.after = c.finalTarget.distance(c.arm.point);
            c.usedWeight = weight;
            c.upper.pose.rotation(c.finalUpper);
            if (c.lower != null) c.lower.pose.rotation(c.finalLower);
            c.debugSaved = true;
        }
    }

    private void blend(Node node, Vector3f before, float weight) {
        node.pose.rotation(angles);
        solved.rotationZYX(angles.z, angles.y, angles.x);
        base.rotationZYX(before.z, before.y, before.x).slerp(solved, weight);
        CollisionTailRig.eulerNear(base.normalize(), before, angles);
        if (angles.isFinite()) node.pose.rotate(angles);
    }
}
