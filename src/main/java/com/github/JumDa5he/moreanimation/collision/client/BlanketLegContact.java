package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.JumDa5he.moreanimation.collision.client.ContactPlan.Constraint;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketSupport.Hands;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 从现有睡姿短暂屈膝和伸脚，不改实体位置。旋转沿真实骨链求解，绘制后恢复睡姿。 */
final class BlanketLegContact {
    private final Constraint left, right;
    private final Vector3f hip = new Vector3f(), knee = new Vector3f(), ankle = new Vector3f();
    private final Vector3f goal = new Vector3f();

    private record Leg(List<String> upper, List<String> lower, List<String> foot) {
        Leg(String side) {
            this(List.of(side + "Leg", "leg" + side, side + "Thigh", "biped" + side + "Leg"),
                    List.of(side + "LowerLeg", side + "Shin", "lowerLeg" + side),
                    List.of(side + "Foot", "foot" + side, side + "Ankle"));
        }
    }

    private static final Leg LEFT = new Leg("Left"), RIGHT = new Leg("Right");
    private static final Map<String, Leg> LIMBS = limbs();

    private static Map<String, Leg> limbs() {
        var limbs = new HashMap<String, Leg>();
        for (var leg : List.of(LEFT, RIGHT)) {
            for (String key : leg.upper) limbs.put(key, leg);
            for (String key : leg.lower) limbs.put(key, leg);
        }
        return Map.copyOf(limbs);
    }

    // 只在绑定模型时为缺失脚骨的腿保留末段方块。常规酒狐直接使用脚骨，无需额外遍历方块。
    static boolean needsEnd(String name, Map<String, ?> parts) {
        var leg = LIMBS.get(name);
        if (leg == null || find(parts, leg.foot) != null) return false;
        return leg.lower.contains(name) || find(parts, leg.lower) == null;
    }

    BlanketLegContact(ContactBones bones) {
        left = bind(bones.nodes, true);
        right = bind(bones.nodes, false);
    }

    private static <T> T find(Map<String, T> parts, List<String> keys) {
        for (String key : keys) {
            var part = parts.get(key);
            if (part != null) return part;
        }
        return null;
    }

    static Constraint bind(Map<String, Node> nodes, boolean left) {
        var leg = left ? LEFT : RIGHT;
        var upper = find(nodes, leg.upper);
        var lower = find(nodes, leg.lower);
        var shoe = find(nodes, leg.foot);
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
