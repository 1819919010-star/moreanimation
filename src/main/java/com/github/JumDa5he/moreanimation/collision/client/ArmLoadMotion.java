package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.CollisionContacts;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.JumDa5he.moreanimation.collision.client.ContactPlan.Constraint;
import com.github.JumDa5he.moreanimation.collision.client.PoseContactRig.Arm;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Objects;
import java.util.stream.Stream;

/**
 * 玩家直接施力、自由挣扎与被握住的手臂共用一个局部求解过程。
 */
final class ArmLoadMotion {
    private final ContactSpace space;
    private final ContactBones bones;
    private final ContactSolver solver;
    private final Arm[] impactArms;
    private final EndEffectorConstraint[] endpoints;
    private final Vector3f shoulder, elbow, wrist;
    private final Vector3f axis = new Vector3f(), bend = new Vector3f();
    private final ArmLoad[] loads = new ArmLoad[2];
    private static final HitRegion[][] ARM_REGIONS = {
            {HitRegion.LEFT_UPPER_ARM, HitRegion.LEFT_FOREARM, HitRegion.LEFT_HAND},
            {HitRegion.RIGHT_UPPER_ARM, HitRegion.RIGHT_FOREARM, HitRegion.RIGHT_HAND}};
    private final Matrix4f inverse = new Matrix4f();
    private final Vector3f palm = new Vector3f(),
            end = new Vector3f(), goal = new Vector3f(), toward = new Vector3f(), origin = new Vector3f(), angles = new Vector3f();
    private final Quaternionf turn = new Quaternionf(), initial = new Quaternionf();

    ArmLoadMotion(ContactBones bones, ContactSpace space, ContactSolver solver, Arm[] arms, EndEffectorConstraint[] endpoints) {
        this.bones = bones;
        this.space = space;
        this.solver = solver;
        this.impactArms = arms;
        this.endpoints = endpoints;
        this.shoulder = solver.shoulder;
        this.elbow = solver.elbow;
        this.wrist = solver.wrist;
    }

    void restore() {
        for (var load : loads) if (load != null) load.restore();
    }

    /**
     * 每条实际有输入的手臂各自保存固定刻的局部增量，不缓存动画作者的基础姿势。
     */
    private static final class ArmLoad {
        final Constraint request = new Constraint();
        final Node[] joints;
        final Vector3f[] before, vectors = {new Vector3f(), new Vector3f(), new Vector3f()};
        final Quaternionf[] prior, current;
        final float[] moment = new float[3];
        final Quaternionf delta = new Quaternionf(), base = new Quaternionf();
        final Vector3f angles = new Vector3f(), target = new Vector3f(), handFollow = new Vector3f(), gripWristBefore = new Vector3f();
        long sampled = Long.MIN_VALUE;
        boolean installed, solved, visibleWrist;

        ArmLoad(Arm a, boolean left) {
            request.arm = new EndEffectorConstraint(left);
            request.upper = a.upper();
            request.lower = a.lower();
            request.tip = a.hand();
            request.localTip.set(a.palm());
            joints = Stream.of(a.upper(), a.lower(), a.hand()).filter(Objects::nonNull).distinct().toArray(Node[]::new);
            before = new Vector3f[joints.length];
            prior = new Quaternionf[joints.length];
            current = new Quaternionf[joints.length];
            for (int i = 0; i < joints.length; i++) {
                before[i] = new Vector3f();
                prior[i] = new Quaternionf();
                current[i] = new Quaternionf();
            }
        }

        void capture() {
            for (int i = 0; i < joints.length; i++) joints[i].pose.rotation(before[i]);
        }

        void restore() {
            if (!installed) return;
            for (int i = 0; i < joints.length; i++) joints[i].pose.rotate(before[i]);
            installed = false;
        }

        void begin(long now) {
            boolean contiguous = sampled == now - 1;
            for (int i = 0; i < joints.length; i++) {
                if (contiguous) prior[i].set(current[i]);
                else prior[i].identity();
                current[i].identity();
            }
            if (!contiguous) request.arm.pole.zero();
            sampled = now;
            solved = false;
        }

        void save(SustainedForcePose hold) {
            for (int i = 0; i < joints.length; i++) {
                joints[i].pose.rotation(angles);
                base.rotationZYX(before[i].z, before[i].y, before[i].x).conjugate();
                current[i].rotationZYX(angles.z, angles.y, angles.x).mul(base).normalize();
                if (hold != null) hold.limitJoint(prior[i], current[i], delta);
            }
        }

        void draw(float t) {
            installed = true;
            for (int i = 0; i < joints.length; i++) {
                var b = before[i];
                delta.set(prior[i]).slerp(current[i], t);
                if (Math.abs(delta.w) >= 1 || (!visibleWrist && joints[i] == request.tip && joints[i] != request.upper && joints[i] != request.lower))
                    continue;
                delta.mul(base.rotationZYX(b.z, b.y, b.x)).normalize();
                CollisionTailRig.eulerNear(delta, b, angles);
                if (angles.isFinite()) joints[i].pose.rotate(angles);
            }
        }
    }

    void apply(EntityMaid maid, LimbImpactState physics, float partial, long tick, double sampleTime, boolean holdingHands) {
        space.invalidate();
        var hold = physics.hold;
        var air = hold != null && hold.suspendedPose() ? hold.suspension : null;
        for (int side = 0; side < impactArms.length; side++) {
            var regions = ARM_REGIONS[side];
            if (air == null && !physics.active(regions[0]) && !physics.active(regions[1]) && !physics.active(regions[2]))
                continue;
            var arm = impactArms[side];
            if (arm == null || !space.visible(arm.hand()) || !space.update(arm.upper())) continue;
            boolean main = (maid.getMainArm() == HumanoidArm.LEFT) == (side == 0);
            var hand = main ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            boolean occupied = endpoints[side].touched || endpoints[side].remaining(sampleTime) > 0
                    || holdingHands
                    || (maid.isUsingItem() && maid.getUsedItemHand() == hand) || (maid.swinging && maid.swingingArm == hand)
                    || ContactSpace.protectedRotation(maid, arm.upper()) || ContactSpace.protectedRotation(maid, arm.lower()) || ContactSpace.protectedRotation(maid, arm.hand());
            if (occupied) {
                if (loads[side] != null) loads[side].sampled = Long.MIN_VALUE;
                if (BoneHitDebug.enabled()) {
                    arm.hand().world.transformPosition(arm.palm(), end);
                    reportArm(maid, physics, regions, end, false, true, "保持已有手部接触或手持动作");
                }
                continue;
            }
            var load = loads[side];
            if (load == null) loads[side] = load = new ArmLoad(arm, side == 0);
            load.visibleWrist = false;
            for (var mesh : arm.palmMeshes())
                if (space.visible(mesh)) {
                    load.visibleWrist = true;
                    break;
                }
            load.capture();
            if (load.sampled != tick) {
                load.begin(tick);
                load.installed = true;
                try {
                    for (int i = 0; i < regions.length; i++)
                        load.moment[i] = physics.amplitude(regions[i], 1, load.vectors[i]);
                    // 腕先接到力，肩肘目标滞后半刻；两者来自同一弹簧，不累加第二份冲量。
                    physics.amplitude(regions[2], .5f, load.handFollow);
                    solveArmLoad(arm, load);
                    boolean grabbed = hold != null && hold.region().arm() && hold.region().left() == (side == 0);
                    if (grabbed && (hold.drives() || air == null)) solveHeldArm(maid, arm, load, hold);
                    else if (air != null) freeArm(maid, arm, load, air);
                    load.save(grabbed ? hold : null);
                } finally {
                    load.restore();
                    space.invalidate();
                }
            }
            load.draw(Math.max(0, Math.min(1, partial)));
            space.invalidate();
            if (BoneHitDebug.enabled()) {
                boolean rigid = arm.lower() == null;
                for (int i = 0; i < regions.length; i++)
                    if (physics.active(regions[i])) {
                        String channels = rigid ? (i == 0 ? "上臂肩轴" : i == 1 ? "单段前臂接触 → 肩轴" : "单段掌部接触 → 肩轴") :
                                (i == 0 ? "上臂主导 / 肩、肘" : i == 1 ? "前臂主导 / 肘、肩" : arm.hand() == arm.lower() ? "前臂承载掌块 / 肩、肘" :
                                        load.visibleWrist ? "掌部主导 / 肩、肘、腕" : "腕端定位 / 肩、肘");
                        LimbImpactState.record(maid, regions[i], space.entityOrigin.add(load.target.x, load.target.y, load.target.z),
                                load.solved, false, channels);
                    }
            }
        }
    }

    private void reportArm(EntityMaid maid, LimbImpactState physics, HitRegion[] regions, Vector3f target, boolean solved,
                           boolean constrained, String channels) {
        var world = space.entityOrigin.add(target.x, target.y, target.z);
        for (var r : regions)
            if (physics.active(r)) LimbImpactState.record(maid, r, world, solved, constrained, channels);
    }

    /**
     * 肘部极向量沿角色外侧略向后，在手越过肩高时保留原来的屈曲面。
     */
    private void elbowPlane(EntityMaid maid, Constraint c) {
        double yaw = Math.toRadians(CollisionContacts.bodyYaw(maid));
        double side = c.arm.left ? 1 : -1;
        axis.set((float) (side * Math.cos(yaw) + .64 * Math.sin(yaw)), 0, (float) (side * Math.sin(yaw) - .64 * Math.cos(yaw)));
        solver.parentInverse.transformDirection(axis).normalize();
        if (c.arm.pole.lengthSquared() < .1f) c.arm.pole.set(axis);
        else c.arm.pole.lerp(axis, .43f).normalize();
    }

    /**
     * 无承重点的手用实际肩腕长度与有效重力求落点，保留微屈肘和手腕的独立余摆。
     */
    private void freeArm(EntityMaid maid, Arm arm, ArmLoad load, SuspensionMotion air) {
        var c = load.request;
        if (!space.update(arm.hand()) || !space.update(arm.upper())) return;
        arm.hand().world.transformPosition(arm.palm(), end);
        arm.upper().world.transformPosition(arm.upper().pivot, shoulder);
        float length = shoulder.distance(end);
        if (arm.lower() != null && space.update(arm.lower())) {
            arm.lower().world.transformPosition(arm.lower().pivot, elbow);
            length = shoulder.distance(elbow) + elbow.distance(end);
        }
        if (length < .04f || length > 2.5f) return;
        double yaw = Math.toRadians(CollisionContacts.bodyYaw(maid));
        float side = c.arm.left ? 1 : -1;
        var v = air.drift(1);
        var trailing = air.trailing(1);
        float weight = Math.min(1, air.air(1) + air.landing(1) * .80f);
        var wave = air.struggle.sample(true, c.arm.left);
        double out = .20 * side + .07 * air.side + wave.out();
        double fore = .08 + .10 * side * v.y + .18 * air.landing(1) + wave.fore();
        // 倒吊后左右肩的世界方位互换，自由臂仍各自向外挥，肘部在回收时主动弯曲。
        out *= Math.cos(air.inversion(1));
        double lift = Math.min(.86, wave.tuck() * 1.48 + Math.abs(wave.out()) * .29);
        toward.set((float) (v.x + Math.cos(yaw) * out - Math.sin(yaw) * fore), (float) (lift - 1),
                (float) (v.z + Math.sin(yaw) * out + Math.cos(yaw) * fore));
        float reach = (float) Math.max(.56, .971 - .055 * Math.abs(v.y) - .05 * air.landing(1) - wave.tuck());
        goal.set(shoulder).add(toward.normalize(reach * length)).lerp(end, 1 - weight);
        load.target.set(goal);
        c.arm.updatePoint(goal);
        c.upper.pose.rotation(c.upperBefore);
        if (c.lower != null) c.lower.pose.rotation(c.lowerBefore);
        c.limited = false;
        c.weight = c.usedWeight = 1;
        if (solver.readChain(c)) elbowPlane(maid, c);
        solver.solveArm(c, true, goal);
        if (load.visibleWrist && arm.hand() != arm.lower() && arm.hand() != arm.upper()) {
            spin(arm.hand(), arm.hand(), arm.palm(), (float) (weight * side * (.13 + .30 * trailing.y + wave.tip())));
        }
        load.solved = true;
    }

    /**
     * 用命中骨自身的材质点作为端点。上臂只解肩轴，前臂和掌心复用肩肘解析解。
     */
    private void solveHeldArm(EntityMaid maid, Arm arm, ArmLoad load, SustainedForcePose hold) {
        var contact = bones.nodes.get(hold.frame.bone());
        if (contact == null || !ContactSpace.under(contact, arm.upper()) || !space.visible(contact)) return;
        var c = load.request;
        var originalTip = c.tip;
        var originalLower = c.lower;
        c.tip = contact;
        c.lower = arm.lower() != null && ContactSpace.under(contact, arm.lower()) ? arm.lower() : null;
        try {
            var at = hold.frame.local();
            c.localTip.set(contact.pivot).add((float) at.x, (float) at.y, (float) at.z);
            contact.world.transformPosition(c.localTip, end);
            arm.upper().world.transformPosition(arm.upper().pivot, shoulder);
            float reach = Math.max(.035f, shoulder.distance(end));
            if (c.lower != null && space.update(c.lower)) {
                c.lower.world.transformPosition(c.lower.pivot, elbow);
                reach = Math.max(reach, shoulder.distance(elbow) + elbow.distance(end));
            }
            if (!hold.displacement(space.entityOrigin, end, 2.24f * reach, toward)) return;
            goal.set(end).add(toward);
            float raised = hold.frame.traction().extension() * (float) hold.weight();
            if (raised > .001f) {
                double yaw = Math.toRadians(CollisionContacts.bodyYaw(maid));
                float sign = c.arm.left ? 1 : -1;
                // 越过肩点时先向外展开，防止手掌穿过面部或两段等长的手臂在肩点内折。
                float clearance = reach * sign * (.18f + .24f * raised + .37f * 4 * raised * (1 - raised));
                float outward = (float) ((goal.x - shoulder.x) * Math.cos(yaw) + (goal.z - shoulder.z) * Math.sin(yaw));
                float correction = sign * Math.max(0, sign * (clearance - outward));
                goal.add((float) Math.cos(yaw) * correction, 0, (float) Math.sin(yaw) * correction);
                float bias = hold.frame.traction().load();
                goal.y = Math.max(goal.y, shoulder.y + reach * (1.86f * bias - .97f));
            }
            load.target.set(goal);
            float before = end.distanceSquared(goal);
            if (before < 1.e-10f) return;
            c.arm.updatePoint(goal);
            c.upper.pose.rotation(c.upperBefore);
            if (c.lower != null) c.lower.pose.rotation(c.lowerBefore);
            c.limited = false;
            c.weight = 1;
            c.usedWeight = 1;
            if (solver.readChain(c)) elbowPlane(maid, c);
            solver.solveArm(c, true, goal);
            boolean wrist = hold.region().segment() == 2 && load.visibleWrist && arm.hand() != arm.upper()
                    && arm.hand() != arm.lower() && ContactSpace.under(contact, arm.hand());
            if (wrist) {
                arm.hand().pose.rotation(load.gripWristBefore);
                solver.align(c, arm.hand(), load.gripWristBefore, contact, c.localTip, load.target, .44f);
            }
            space.update(contact);
            contact.world.transformPosition(c.localTip, end);
            if (!end.isFinite() || end.distanceSquared(load.target) > before + .000001f) {
                c.upper.pose.rotate(c.upperBefore);
                if (c.lower != null) c.lower.pose.rotate(c.lowerBefore);
                if (wrist) arm.hand().pose.rotate(load.gripWristBefore);
                space.invalidate();
            } else load.solved = true;
        } finally {
            c.tip = originalTip;
            c.lower = originalLower;
            c.localTip.set(arm.palm());
        }
    }

    private void solveArmLoad(Arm arm, ArmLoad load) {
        var c = load.request;
        arm.upper().world.transformPosition(arm.upper().pivot, shoulder);
        arm.hand().world.transformPosition(arm.palm(), wrist);
        float length = shoulder.distance(wrist);
        boolean two = arm.lower() != null && space.update(arm.lower());
        if (two) {
            arm.lower().world.transformPosition(arm.lower().pivot, elbow);
            length = shoulder.distance(elbow) + elbow.distance(wrist);
        }
        load.target.set(wrist);
        if (!Float.isFinite(length) || length < .006f) return;
        var upper = load.vectors[0];
        var fore = load.vectors[1];
        var palm = load.vectors[2];
        load.target.fma(.50f * length, upper).fma(.68f * length, fore).fma(length, load.handFollow);
        c.arm.updatePoint(load.target);
        c.weight = 1;
        c.limited = false;
        arm.upper().pose.rotation(c.upperBefore);
        if (arm.lower() != null) arm.lower().pose.rotation(c.lowerBefore);
        if (upper.lengthSquared() + fore.lengthSquared() + palm.lengthSquared() + load.handFollow.lengthSquared() < 1e-10f
                && Math.abs(load.moment[0]) + Math.abs(load.moment[1]) + Math.abs(load.moment[2]) < 1e-6f) return;
        float shoulderTurn = two ? load.moment[0] : load.moment[0] + .70f * load.moment[1] + .40f * load.moment[2];
        spin(arm.upper(), two ? arm.lower() : arm.hand(), two ? arm.lower().pivot : arm.palm(), shoulderTurn);
        if (two) spin(arm.lower(), arm.hand(), arm.palm(), load.moment[1]);
        if (two && solver.readChain(c)) {
            // 动画已明确屈肘时，以这一刻实际的肘面为准；近乎伸直时才沿用上一刻的参考。
            axis.set(wrist).sub(shoulder);
            if (axis.lengthSquared() > 1e-8f) {
                axis.normalize();
                bend.set(elbow).sub(shoulder);
                float segment = bend.lengthSquared();
                bend.fma(-bend.dot(axis), axis);
                if (bend.lengthSquared() > segment * .0064f) c.arm.pole.set(bend).normalize();
            }
            c.arm.samplePole(shoulder, elbow, wrist, axis, bend);
            // 上臂受力改变肘的指向；直接作用前臂时保留一部分腕目标，并约束原肘面。
            toward.set(upper).mul(1.7f).fma(1.25f, fore);
            solver.parentInverse.transformDirection(toward);
            if (toward.lengthSquared() > .50f) toward.normalize().mul(.70f);
            if (c.arm.pole.lengthSquared() < 1e-8f) c.arm.pole.set(c.arm.left ? 1 : -1, 0, -.35f).normalize();
            load.angles.set(c.arm.pole);
            c.arm.pole.add(toward).normalize();
        }
        arm.hand().world.transformPosition(arm.palm(), end);
        float before = end.distance(load.target);
        goal.set(load.target);
        solver.solveArm(c, false, goal);
        if (two && load.angles.lengthSquared() > .5f) c.arm.pole.set(load.angles);
        space.update(arm.hand());
        arm.hand().world.transformPosition(arm.palm(), end);
        float after = end.distance(load.target);
        if (!Float.isFinite(after) || after > before + .0001f) {
            arm.upper().pose.rotate(c.upperBefore);
            if (arm.lower() != null) arm.lower().pose.rotate(c.lowerBefore);
            space.invalidate();
        } else load.solved = true;
        // 真实腕关节只在掌部受到输入时增加局部偏转，作用在掌心的力仍由肩肘承担端点位移。
        if (load.visibleWrist && arm.hand() != arm.upper() && arm.hand() != arm.lower()) {
            float angle = Math.max(-.40f, Math.min(.40f, load.moment[2]));
            if (Math.abs(angle) > 1e-6f || palm.lengthSquared() > 1e-10f) {
                var wristParent = arm.hand().parent == null ? space.root : arm.hand().parent.world;
                if (arm.hand().parent != null) space.update(arm.hand().parent);
                inverse.set(wristParent).invert().transformDirection(toward.set(palm));
                if (toward.lengthSquared() > .14f) toward.normalize().mul(.37f);
                arm.hand().pose.rotation(angles);
                initial.rotationZYX(angles.z, angles.y, angles.x);
                var source = two ? arm.lower() : arm.upper();
                space.update(source);
                space.update(arm.hand());
                source.world.transformPosition(source.pivot, origin);
                arm.hand().world.transformPosition(arm.palm(), axis).sub(origin);
                inverse.transformDirection(axis);
                if (axis.lengthSquared() < 1e-9f) return;
                axis.normalize();
                axis.cross(toward, bend);
                turn.identity();
                if (bend.lengthSquared() > 1e-9f) {
                    float tilt = bend.length();
                    turn.rotationAxis(tilt, bend.div(tilt));
                }
                turn.rotateAxis(angle, axis).mul(initial).normalize();
                CollisionTailRig.eulerNear(turn, angles, toward);
                if (toward.isFinite()) {
                    arm.hand().pose.rotate(toward);
                    space.invalidate(arm.hand());
                }
            }
        }
    }

    private void spin(Node joint, Node endBone, Vector3f tip, float angle) {
        if (Math.abs(angle) < 1e-6f || !space.update(joint) || !space.update(endBone)) return;
        joint.world.transformPosition(joint.pivot, origin);
        endBone.world.transformPosition(tip, axis).sub(origin);
        inverse.set(joint.parent == null ? space.root : joint.parent.world).invert().transformDirection(axis);
        if (!axis.isFinite() || axis.lengthSquared() < 1e-9f) return;
        joint.pose.rotation(angles);
        initial.rotationZYX(angles.z, angles.y, angles.x);
        turn.rotationAxis(Math.max(-.4f, Math.min(.4f, angle)), axis.normalize()).mul(initial);
        CollisionTailRig.eulerNear(turn, angles, toward);
        if (toward.isFinite()) {
            joint.pose.rotate(toward);
            space.invalidate(joint);
        }
    }
}
