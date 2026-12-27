package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.JumDa5he.moreanimation.collision.client.ContactPlan.Kind;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * 使用可控的骨骼读写接口检验接触排他、有限位移和撤回顺序。
 */
public final class ContactPlanCheck {
    static final class Joint implements ContactBones.Access {
        final Vector3f location = new Vector3f();
        final Vector3f rotation = new Vector3f();
        boolean inverted;

        public void append(Matrix4f out) {
            out.translate(location).rotateZYX(rotation.z, rotation.y, rotation.x);
        }

        public void rotation(Vector3f out) {
            out.set(rotation);
        }

        public void rotate(Vector3f value) {
            rotation.set(value);
        }

        public void position(Vector3f out) {
            out.set(location);
        }

        public void move(Vector3f value) {
            location.set(value);
        }

        public void offset(Vector3f delta, Vector3f out) {
            out.set(delta).mul(inverted ? -1 : 1);
        }

        public boolean childrenVisible() {
            return true;
        }

        public boolean visible() {
            return true;
        }
    }

    private static Node node(String name) {
        return new Node(name, "", new Joint(), new Vector3f(), List.of());
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        ContactSpace space = new ContactSpace();
        ContactPlan plan = new ContactPlan(2);
        ContactSolver solver = new ContactSolver(space);
        Node left = node("LeftHand");
        Node right = node("RightHand");
        Node head = node("Head");
        Node ear = node("Left_ear");

        plan.reserve(Kind.SELF, left, left.pivot, null, left, null, "tail_1", 1);
        plan.reserve(Kind.HOLD, right, right.pivot, null, right, null, null, 1);
        check(plan.size() == 2, "两只手可同时使用");
        check(plan.reserve(Kind.BRUSH, ear, ear.pivot, null, left, right, null, 1) == null
                && plan.holdsTail("tail_1") && plan.size() == 2, "被拒绝的约束不能先挤走低优先项");
        check(plan.reserve(Kind.HOLD, left, left.pivot, null, left, null, null, 1) != null
                && !plan.holdsTail("tail_1") && plan.size() == 2, "牵手应接替自摸");
        plan.restore();

        for (int repeat = 0; repeat < 20; repeat++) {
            var joint = (Joint) head.pose;
            joint.inverted = repeat % 2 != 0;
            space.invalidate();
            check(space.update(head), "不能读取头部");
            var c = plan.reserve(Kind.FACE, head, head.pivot, head, null, null, null, .85f);
            check(plan.reserve(Kind.BRUSH, ear, ear.pivot, head, null, null, null, 1) == null,
                    "已占用的头部不能再次写入");
            c.targetPoint.set(.18f, .02f, -.06f);
            solver.solve(null, plan, null, 0);
            if (joint.inverted) {
                check(c.limited && joint.location.lengthSquared() == 0 && c.after == c.before, "误差增大必须回退");
            } else {
                check(c.after < c.before && joint.location.length() <= .09501f, "修正必须收敛且限幅");
            }
            plan.restore();
            check(joint.location.lengthSquared() == 0 && plan.size() == 0, "共享骨骼残留修正");
        }
        System.out.println("通过接触优先级、握手互斥、头部限幅、异常回退及重复还原检查");
    }
}
