package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.JumDa5he.moreanimation.collision.CollisionContacts;
import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 单腿受力时先把骨盆和上身作为整体绕双髋中心转动，肩、腰、膝随后只需求剩余角度。 */
final class SuspensionPivot {
    private final Node left, right;
    private final Branch[] branches;
    private final Matrix4f root = new Matrix4f(), matrix = new Matrix4f();
    private final Vector3f center = new Vector3f(), point = new Vector3f(), delta = new Vector3f(), axis = new Vector3f();
    private final Quaternionf rotation = new Quaternionf(), base = new Quaternionf();
    private int applied;
    private int shifted;
    private GripProjection preview;

    /** 有的原生骨架将头、身体和四肢并列。所有顶层分支必须使用同一个转轴和同一个角度。 */
    private static final class Branch {
        final Node node;
        final Vector3f position = new Vector3f(), angles = new Vector3f();
        final Vector3f moved = new Vector3f(), turned = new Vector3f();
        final Vector3f beforeShift = new Vector3f(), shifted = new Vector3f();

        Branch(Node node) { this.node = node; }
    }

    SuspensionPivot(ContactBones bones) {
        var map = bones.nodes;
        left = map.getOrDefault("LeftLeg", map.get("legLeft"));
        right = map.getOrDefault("RightLeg", map.get("legRight"));
        branches = map.values().stream().filter(node -> node.parent == null).map(Branch::new).toArray(Branch[]::new);
    }

    private boolean chain(Node node, int depth) {
        if (node == null || depth > 64) return false;
        if (node.parent == null) matrix.identity();
        else if (!chain(node.parent, depth+1)) return false;
        node.pose.append(matrix);
        return true;
    }

    private boolean hip(Node node, Vector3f out) {
        if (!chain(node, 0) || Math.abs(matrix.determinant3x3()) < 1e-8f) return false;
        return matrix.transformPosition(node.pivot, out).isFinite();
    }

    /** 先完整计算并检查各分支。骨架不完整、几何退化或通道被占用时沿用局部求解。 */
    boolean apply(EntityMaid maid, PoseStack stack, float partial, SuspensionMotion motion) {
        float strength = motion.inversion(partial);
        if (strength < .0001f || stack == null || maid.isSleeping() || maid.isPassenger() || branches.length == 0
                || !StandingHandRenderSpace.modelRelativeToWorld(stack.last().pose(), maid.getPosition(partial), root)
                || !hip(left, center) || !hip(right, point) || center.distanceSquared(point) > 4) return false;
        center.lerp(point, .5f);
        double yaw = Math.toRadians(Mth.rotLerp(partial, maid.yBodyRotO, CollisionContacts.bodyYaw(maid)));
        float c = (float)Math.cos(yaw), s = (float)Math.sin(yaw);
        float roll = -motion.side * .9695f;
        float pitch = .245f;
        axis.set(c*pitch - s*roll, 0, s*pitch + c*roll);
        boolean mirror = root.determinant3x3() < 0;
        root.invert().transformDirection(axis).normalize();
        if (mirror) axis.negate();
        if (!axis.isFinite()) return false;
        rotation.rotationAxis(strength, axis);
        for (Branch b : branches) {
            var n = b.node;
            if ((ProtectedExpressionBones.channels(maid, n.name)
                    & (ProtectedExpressionBones.POSITION | ProtectedExpressionBones.ROTATION)) != 0) return false;
            n.pose.position(b.position);
            n.pose.rotation(b.angles);
            matrix.identity();
            n.pose.append(matrix);
            matrix.transformPosition(n.pivot, point).sub(center);
            rotation.transform(point, delta).sub(point);
            n.pose.offset(delta, b.moved);
            b.moved.add(b.position);
            base.rotationZYX(b.angles.z, b.angles.y, b.angles.x).premul(rotation).normalize();
            CollisionTailRig.eulerNear(base, b.angles, b.turned);
            if (!b.moved.isFinite() || !b.turned.isFinite()) return false;
        }
        for (Branch b : branches) {
            applied++;
            b.node.pose.move(b.moved);
            b.node.pose.rotate(b.turned);
        }
        return true;
    }

    /** 在手掌、鞋面、耳尾全部完成求解之后读取最初咬住的局部交点，整条骨架等量平移。 */
    void project(EntityMaid maid, PoseStack stack, float partial, SustainedForcePose hold, ContactBones bones) {
        var origin = maid.getPosition(partial);
        if (stack == null || branches.length == 0
                || !StandingHandRenderSpace.modelRelativeToWorld(stack.last().pose(), origin, root)) return;
        var n = bones.nodes.get(hold.frame.bone());
        if (!chain(n, 0)) return;
        var at = hold.frame.local();
        point.set(n.pivot).add((float)at.x, (float)at.y, (float)at.z);
        matrix.transformPosition(point);
        root.transformPosition(point);
        if (!point.isFinite()) return;
        var offset = hold.projection.follow(maid, hold, origin, origin.add(point.x, point.y, point.z), partial);
        if (offset.lengthSqr() < 1.e-8) return;
        delta.set((float)offset.x, 0, (float)offset.z);
        root.invert().transformDirection(delta);
        for (Branch b : branches) {
            if ((ProtectedExpressionBones.channels(maid, b.node.name) & ProtectedExpressionBones.POSITION) != 0) return;
            b.node.pose.position(b.beforeShift);
            b.node.pose.offset(delta, b.shifted);
            if (!b.shifted.add(b.beforeShift).isFinite()) return;
        }
        for (Branch b : branches) {
            shifted++;
            b.node.pose.move(b.shifted);
        }
        preview = hold.projection;
        preview.rendered = offset;
    }

    boolean restoreProjection(boolean verify) {
        boolean ok = true;
        if (preview != null) preview.rendered = Vec3.ZERO;
        preview = null;
        while (shifted > 0) {
            Branch b = branches[--shifted];
            b.node.pose.move(b.beforeShift);
            if (verify) {
                b.node.pose.position(point);
                ok &= point.equals(b.beforeShift);
            }
        }
        return ok;
    }

    boolean restore(boolean verify) {
        boolean ok = true;
        while (applied > 0) {
            Branch b = branches[--applied];
            b.node.pose.rotate(b.angles);
            b.node.pose.move(b.position);
            if (verify) {
                b.node.pose.rotation(point);
                ok &= point.equals(b.angles);
                b.node.pose.position(point);
                ok &= point.equals(b.position);
            }
        }
        return ok;
    }
}
