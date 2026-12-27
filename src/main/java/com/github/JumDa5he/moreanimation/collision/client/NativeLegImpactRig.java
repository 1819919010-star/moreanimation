package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;

import static com.github.JumDa5he.moreanimation.collision.HitRegion.*;

/**
 * 单段腿的三处接触都通过实际髋轴转动。没有活动膝踝的模型不写虚构关节。
 */
final class NativeLegImpactRig {
    private static final HitRegion[] LEFT = {LEFT_THIGH, LEFT_SHIN, LEFT_FOOT};
    private static final HitRegion[] RIGHT = {RIGHT_THIGH, RIGHT_SHIN, RIGHT_FOOT};
    private final Leg left, right;
    private final Matrix4f root = new Matrix4f(), parent = new Matrix4f(), world = new Matrix4f(), inverse = new Matrix4f();
    private final Vector3f hip = new Vector3f(), tip = new Vector3f(), force = new Vector3f(), offset = new Vector3f();
    private final Vector3f from = new Vector3f(), to = new Vector3f(), angles = new Vector3f();
    private final Quaternionf base = new Quaternionf(), turn = new Quaternionf();

    private static final class Leg {
        final ContactBones.Node bone;
        final ContactBones.Node[] parents;
        final HitRegion[] regions;
        final Vector3f sole, saved = new Vector3f(), target = new Vector3f();
        final Quaternionf previous = new Quaternionf(), current = new Quaternionf();
        long tick = Long.MIN_VALUE;
        final Vector3f savedPosition = new Vector3f();
        boolean painted, lifted;

        Leg(ContactBones.Node bone, ContactBones.Node[] parents, Vector3f sole, HitRegion[] regions) {
            this.bone = bone;
            this.parents = parents;
            this.sole = sole;
            this.regions = regions;
        }

        void restore() {
            if (painted) bone.pose.rotate(saved);
            if (lifted) bone.pose.move(savedPosition);
            painted = lifted = false;
        }
    }

    private NativeLegImpactRig(Leg left, Leg right) {
        this.left = left;
        this.right = right;
    }

    static NativeLegImpactRig bind(ContactBones bones) {
        Leg left = bind(bones.nodes.get("legLeft"), LEFT), right = bind(bones.nodes.get("legRight"), RIGHT);
        return left == null && right == null ? null : new NativeLegImpactRig(left, right);
    }

    private static Leg bind(ContactBones.Node bone, HitRegion[] regions) {
        if (bone == null) return null;
        var parents = new ArrayList<ContactBones.Node>();
        for (var p = bone.parent; p != null; p = p.parent) {
            if (parents.size() == 64 || parents.contains(p)) return null;
            parents.add(p);
        }
        ContactBones.Box main = null;
        float length = 0;
        for (var box : bone.boxes) {
            var a = box.min();
            var b = box.max();
            float h = b.y - a.y;
            if (h > length && h > .075f && b.x - a.x <= 1.30f * h && b.z - a.z <= 1.30f * h) {
                length = h;
                main = box;
            }
        }
        if (main == null) return null;
        var sole = new Vector3f(main.min()).add(main.max()).mul(.5f);
        sole.y = Math.abs(main.max().y) >= Math.abs(main.min().y) ? main.max().y : main.min().y;
        return new Leg(bone, parents.toArray(ContactBones.Node[]::new), sole, regions);
    }

    void draw(EntityMaid maid, PoseContactRig contacts, LimbImpactState state, CollisionLegMotion motion, float partial) {
        boolean hanging = state != null && state.hold != null && state.hold.suspendedPose();
        if (!hanging && motion.travelStep()) {
            if (maid.isSleeping() || !contacts.copyBedRoot(root)) return;
            drawStep(maid, left, 0, motion.travelPose(), partial);
            drawStep(maid, right, 1, motion.travelPose(), partial);
            return;
        }
        if (state == null) return;
        if (maid.isSleeping() || !contacts.copyBedRoot(root)) return;
        draw(maid, state, left, partial);
        draw(maid, state, right, partial);
    }

    /**
     * 单块腿通过真实髋轴摆动。每次从该帧步态读取髋到鞋的方向，承重侧反解到静止的世界落脚点。
     */
    private void drawStep(EntityMaid maid, Leg leg, int side, FootTravel travel, float partial) {
        if (leg == null || !leg.bone.pose.visible()) return;
        parent.set(root);
        for (int i = leg.parents.length - 1; i >= 0; i--) {
            var p = leg.parents[i].pose;
            if (!p.childrenVisible()) return;
            p.append(parent);
        }
        if (!Float.isFinite(parent.determinant3x3()) || Math.abs(parent.determinant3x3()) < 1.e-8f) return;
        leg.bone.pose.rotation(leg.saved);
        world.set(parent);
        leg.bone.pose.append(world);
        world.transformPosition(leg.bone.pivot, hip);
        world.transformPosition(leg.sole, tip);
        float length = tip.distance(hip);
        if (length < .08 || length > 2.9) return;
        var origin = maid.getPosition(partial);
        var sole = origin.add(tip.x, tip.y, tip.z);
        var goal = travel.target(maid, side, sole, length, origin);
        to.set((float) (goal.x - origin.x) - hip.x, (float) (goal.y - origin.y) - hip.y, (float) (goal.z - origin.z) - hip.z);
        inverse.set(parent).invert();
        inverse.transformDirection(from.set(tip).sub(hip)).normalize();
        inverse.transformDirection(to).normalize();
        if (!to.isFinite() || !from.isFinite()) return;
        turn.rotationTo(from, to);
        float angle = turn.angle();
        if (angle > Math.PI) angle = (float) (2 * Math.PI - angle);
        float mix = travel.weight() * Math.min(1, .77f / Math.max(.00001f, angle));
        base.identity().slerp(turn, mix);
        turn.rotationZYX(leg.saved.z, leg.saved.y, leg.saved.x);
        BoneAngles.near(base.mul(turn), leg.saved, angles);
        if (!angles.isFinite()) return;
        leg.bone.pose.rotate(angles);
        leg.painted = true;
        // 单块腿没有膝盖可以缩短，给出受限的提髋量，补回摆动脚到目标鞋底所差的垂直高度。
        world.set(parent);
        leg.bone.pose.append(world);
        world.transformPosition(leg.sole, tip);
        float dy = Mth.clamp((float) (goal.y - origin.y) - tip.y, -.07f * length, .18f * length) * travel.weight();
        if (Math.abs(dy) > .00001f) {
            leg.bone.pose.position(leg.savedPosition);
            inverse.transformDirection(offset.set(0, dy, 0));
            leg.bone.pose.offset(offset, offset);
            offset.add(leg.savedPosition);
            leg.bone.pose.move(offset);
            leg.lifted = true;
        }
    }

    private void draw(EntityMaid maid, LimbImpactState state, Leg leg, float partial) {
        if (leg == null || !leg.bone.pose.visible()) return;
        var r = leg.regions;
        var suspension = state.hold != null && state.hold.suspendedPose() ? state.hold.suspension : null;
        if (suspension == null && !state.active(r[0]) && !state.active(r[1]) && !state.active(r[2])) return;
        leg.bone.pose.rotation(leg.saved);
        long now = maid.level().getGameTime();
        if (leg.tick != now) {
            parent.set(root);
            for (int i = leg.parents.length - 1; i >= 0; i--) {
                var ancestor = leg.parents[i].pose;
                if (!ancestor.childrenVisible()) return;
                ancestor.append(parent);
            }
            if (!Float.isFinite(parent.determinant3x3()) || Math.abs(parent.determinant3x3()) < 1e-8f) return;
            world.set(parent);
            leg.bone.pose.append(world);
            world.transformPosition(leg.bone.pivot, hip);
            world.transformPosition(leg.sole, tip);
            float length = tip.distance(hip);
            if (!Float.isFinite(length) || length < .035f || length > 3) return;
            // 已着地的刚性腿只做小幅摆动，坐姿则保留当前折髋基姿。
            boolean grounded = maid.onGround() && !maid.isPassenger() && !maid.isInSittingPose()
                    && !maid.isMaidInSittingPose() && !maid.isOrderedToSit();
            offset.zero();
            for (int i = 0; i < 3; i++)
                if (state.active(r[i])) {
                    state.amplitude(r[i], 1, force);
                    offset.fma(length * (.62f + .20f * i), force);
                }
            var hold = state.hold;
            if (hold != null && hold.region().leg() && hold.frame.bone().equals(leg.bone.name)) {
                var at = hold.frame.local();
                world.transformPosition(from.set((float) at.x, (float) at.y, (float) at.z));
                if (hold.displacement(maid.getPosition(partial), from, length * .61f, to)) offset.add(to);
            }
            float limit = length * (grounded ? .37f : .48f);
            if (offset.lengthSquared() > limit * limit) offset.normalize(limit);
            if (grounded && offset.y < 0) offset.y = 0;
            leg.target.set(tip).add(offset);
            if (suspension != null && !maid.isMaidInSittingPose()) {
                double yaw = Math.toRadians(com.github.JumDa5he.moreanimation.collision.CollisionContacts.bodyYaw(maid));
                float side = r[0].left() ? 1 : -1;
                float c = (float) Math.cos(yaw), s = (float) Math.sin(yaw);
                if (suspension.holdsLeg(r[0].left())) {
                    to.set(tip).sub(hip);
                    suspension.raisedLeg(to, c, s, side, length, suspension.legGrip());
                } else suspension.freeLeg(to, c, s, side, length, 1);
                if (to.lengthSquared() > 1.e-7f) to.normalize(length);
                leg.target.lerp(to.add(hip), suspension.air(1));
            }
            inverse.set(parent).invert();
            inverse.transformDirection(from.set(tip).sub(hip)).normalize();
            inverse.transformDirection(to.set(leg.target).sub(hip)).normalize();
            if (!from.isFinite() || !to.isFinite()) return;
            base.rotationZYX(leg.saved.z, leg.saved.y, leg.saved.x);
            turn.rotationTo(from, to);
            boolean recent = leg.tick != Long.MIN_VALUE && now > leg.tick && now - leg.tick <= (suspension == null ? 1 : 5);
            if (recent) leg.previous.set(leg.current);
            else leg.previous.identity();
            leg.current.set(base).conjugate().mul(turn).mul(base).normalize();
            if (!recent && suspension != null && suspension.air(1) > .85f) leg.previous.set(leg.current);
            else if (hold != null && hold.region().leg() && hold.frame.bone().equals(leg.bone.name))
                hold.limitJoint(leg.previous, leg.current, turn);
            leg.tick = now;
        }
        base.rotationZYX(leg.saved.z, leg.saved.y, leg.saved.x);
        base.mul(turn.set(leg.previous).slerp(leg.current, Mth.clamp(partial, 0, 1)));
        CollisionTailRig.eulerNear(base, leg.saved, angles);
        if (!angles.isFinite()) return;
        leg.bone.pose.rotate(angles);
        leg.painted = true;
        if (BoneHitDebug.enabled()) {
            var target = maid.getPosition(partial).add(leg.target.x, leg.target.y, leg.target.z);
            for (var region : r)
                if (state.active(region))
                    LimbImpactState.record(maid, region, target, false, false, "单段腿 / 实际髋轴");
        }
    }

    void restore() {
        if (left != null) left.restore();
        if (right != null) right.restore();
    }
}
