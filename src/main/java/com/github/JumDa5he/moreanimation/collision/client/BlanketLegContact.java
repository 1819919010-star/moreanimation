package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.JumDa5he.moreanimation.collision.client.ContactPlan.Constraint;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketSupport.Hands;
import org.joml.Vector3f;

/** 从现有睡姿短暂屈膝和伸脚，不改实体位置。旋转沿真实骨链求解，绘制后恢复睡姿。 */
final class BlanketLegContact {
    private final Constraint left, right;
    private final Vector3f hip = new Vector3f(), knee = new Vector3f(), ankle = new Vector3f();
    private final Vector3f goal = new Vector3f();

    BlanketLegContact(ContactBones bones) {
        left = bind(bones, "Left");
        right = bind(bones, "Right");
    }

    private static Node find(ContactBones bones, String... names) {
        for (var key : names) {
            var node = bones.nodes.get(key);
            if (node != null) return node;
        }
        return null;
    }

    private static Constraint bind(ContactBones bones, String side) {
        var upper = find(bones, side + "Leg", "leg" + side, side + "Thigh", "biped" + side + "Leg");
        var lower = find(bones, side + "LowerLeg", side + "Shin", "lowerLeg" + side);
        var shoe = find(bones, side + "Foot", "foot" + side, side + "Ankle");
        if (upper == null) return null;
        if (!ContactSpace.under(lower, upper)) lower = null;
        var c = new Constraint();
        c.upper = upper;
        c.lower = lower;
        var end = lower != null ? lower : upper;
        if (ContactSpace.under(shoe, end)) {
            c.tip = shoe;
            c.localTip.set(shoe.pivot);
        } else {
            // 单段方块腿和无脚骨模型取离关节最远的鞋底中心。
            c.tip = end;
            double far = 0;
            for (var box : end.boxes) {
                float y = Math.abs(box.min().y - end.pivot.y) > Math.abs(box.max().y - end.pivot.y)
                        ? box.min().y : box.max().y;
                if (Math.abs(y - end.pivot.y) <= far) continue;
                far = Math.abs(y - end.pivot.y);
                c.localTip.set(box.min()).lerp(box.max(), .5f);
                c.localTip.y = y;
            }
            if (far < .01) return null;
        }
        return c;
    }

    private double score(Constraint c, ContactSpace space, Hands hands) {
        if (c == null || !space.update(c.tip) || !space.update(c.upper)) return Double.NEGATIVE_INFINITY;
        c.upper.world.transformPosition(c.upper.pivot, hip);
        var facing = hands.bed().facing();
        return hip.y + hands.kick().side() * (hip.z * facing.getStepX() - hip.x * facing.getStepZ());
    }

    void solve(ContactSpace space, ContactSolver solver, Hands hands) {
        double a = score(left, space, hands), b = score(right, space, hands);
        if (!Double.isFinite(Math.max(a, b))) return;
        Constraint c = a >= b ? left : right;
        c.upper.world.transformPosition(c.upper.pivot, hip);
        c.tip.world.transformPosition(c.localTip, ankle);
        Node bend = c.lower == null ? c.tip : c.lower;
        Vector3f at = c.lower == null ? c.localTip : c.lower.pivot;
        bend.world.transformPosition(at, knee);
        if (!ankle.isFinite() || !knee.isFinite() || hip.distance(knee) < .025f) return;
        var facing = hands.bed().facing();
        float lift = (float) hands.kick().bend(), extend = (float) hands.kick().stretch();
        int fx = facing.getStepX(), fz = facing.getStepZ();
        c.upper.pose.rotation(c.upperBefore);
        if (c.lower != null) c.lower.pose.rotation(c.lowerBefore);
        c.corrected = true;
        float back = .072f * lift - .04f * extend;
        float out = hands.kick().side() * .047f * extend;
        goal.set(knee).add(fx * back - fz * out, .165f * lift + .068f * extend, fz * back + fx * out);
        solver.align(c, c.upper, c.upperBefore, bend, at, goal, c.lower == null ? .33f : .61f);
        if (c.lower != null) {
            back = .14f * lift - .135f * extend;
            goal.set(ankle).add(fx * back - fz * out, .07f * lift + .108f * extend, fz * back + fx * out);
            solver.align(c, c.lower, c.lowerBefore, c.tip, c.localTip, goal, .72f);
        }
    }

    void restore() {
        if (left != null) left.restore();
        if (right != null) right.restore();
    }
}
