package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.sleepblanket.BlanketSupport;
import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.JumDa5he.moreanimation.compat.event.HeartCircle;
import com.github.JumDa5he.moreanimation.hand.client.HandPairView;
import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.client.StandingHandClient;
import com.github.JumDa5he.moreanimation.client.StandingHandPose;
import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.JumDa5he.moreanimation.client.TailInteractionState;
import com.github.JumDa5he.moreanimation.collision.CollisionContacts;
import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.JumDa5he.moreanimation.collision.client.ContactPlan.Constraint;
import com.github.JumDa5he.moreanimation.collision.client.ContactPlan.Kind;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.network.FacePoseData;
import com.github.JumDa5he.moreanimation.groom.GroomingClient;
import com.github.JumDa5he.moreanimation.groom.GroomingGeometry;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 先记录本次实际绘制姿势中的接触关系，再在碰撞叠加之后局部纠正端点。
 */
public final class PoseContactRig {
    private static final float TOUCH_DISTANCE = .082f;
    private final ContactBones bones;
    private final Matrix4f inverse = new Matrix4f();
    private final Vector3f local = new Vector3f(), closest = new Vector3f(), sample = new Vector3f(), palm = new Vector3f(),
            end = new Vector3f(), toward = new Vector3f(), origin = new Vector3f(), angles = new Vector3f();
    private final Quaternionf turn = new Quaternionf(), initial = new Quaternionf();
    private final Node head, leftEar, rightEar, pelvis;
    private final Node[] beltChain;
    private HeartContact heart;
    private BlanketContact blanket;
    private BlanketLegContact blanketLegs;
    private BlanketSupport.Hands tuck;
    private final Node upperSpine;
    private final Node[] secondary;
    private final Vector3f[] swayBase;
    private final float[] hairGain;
    private final BitSet swaying = new BitSet();
    private final Vector3f[] beltBase = {new Vector3f(), new Vector3f(), new Vector3f()};
    private boolean beltTurned;
    private final Vector3f pelvisBase = new Vector3f();
    private boolean pelvisShifted;
    private final Arm[] arms;
    private final ArmLoadMotion armLoads;
    private final ContactSpace space = new ContactSpace();
    private final ContactSolver solver = new ContactSolver(space);
    private final Tail[] tails;
    private final ContactPlan plan;
    private String trackKey;
    private final boolean[] armTracks = new boolean[2];
    private boolean unavailable, missingPlayerPalm;
    private StandingHandPose handPose;
    private final EndEffectorConstraint[] endpoints = {new EndEffectorConstraint(true), new EndEffectorConstraint(false)};
    private final Tail[] cachedTails = new Tail[2];
    private final Node[] cachedTargets = new Node[2];
    private final long[] nextSearch = {Long.MIN_VALUE, Long.MIN_VALUE};
    private final Vector3f shoulder = new Vector3f(), elbow = new Vector3f(), axis = new Vector3f(), bend = new Vector3f();
    private double sampleTime = Double.NaN;
    private long tick, sourceStart, discoveryStart = Long.MIN_VALUE;
    private Object source;
    private boolean hasSampleTime;

    ContactBones boundBones() {
        return bones;
    }

    boolean beginAppendages() {
        space.invalidate();
        return !unavailable && space.entityOrigin != null;
    }

    boolean sampleAppendage(Node node) {
        return space.update(node);
    }

    void appendageChanged(Node node) {
        space.invalidate(node);
    }

    boolean copyBedRoot(Matrix4f dest) {
        if (unavailable || space.entityOrigin == null) return false;
        dest.set(space.root);
        return true;
    }

    record Arm(Node upper, Node lower, Node hand, Vector3f palm, Node[] palmMeshes) {
    }

    private static final Node[] NO_MESH = new Node[0];

    private record Tail(String name, Node[] segments, boolean[] tracked, TailContact correction) {
    }

    private Vec3 lastPointer;
    private Node pinnedSegment;
    private final Vector3f pinnedLocal = new Vector3f();

    public static PoseContactRig gecko(AnimatedGeoModel model) {
        return new PoseContactRig(ContactBones.gecko(model));
    }

    public static PoseContactRig bedrock(Map<String, BedrockPart> parts) {
        return new PoseContactRig(ContactBones.bedrock(parts));
    }

    public static PoseContactRig ysm(EntityMaid maid, Object runtime, Map<String, Object> actual) {
        try {
            var bones = ContactBones.ysm(maid, runtime, actual);
            return bones == null ? null : new PoseContactRig(bones);
        } catch (Exception | LinkageError ignored) {
            return null;
        }
    }

    private PoseContactRig(ContactBones bones) {
        this.bones = bones;
        head = find("Head", "head", "Head2", "mHead");
        Node hip = find("Pelvis", "pelvis", "Hips", "Hip", "AllBody", "LowerBody");
        Node torso = find("UpperBody", "UpBody", "Body", "body");
        pelvis = hip != torso && ContactSpace.under(torso, hip) && ContactSpace.under(find("LeftLeg", "legLeft"), hip)
                && ContactSpace.under(find("RightLeg", "legRight"), hip) ? hip : null;
        Node belt = find("DownBody", "LowerBody", "Pelvis", "Hips", "Hip");
        Node leftHip = find("LeftLeg", "legLeft"), rightHip = find("RightLeg", "legRight");
        beltChain = belt != null && !ContactSpace.under(torso, belt) && ContactSpace.under(leftHip, belt) && ContactSpace.under(rightHip, belt)
                ? new Node[]{belt, leftHip, rightHip} : null;
        Node left = null, right = null;
        for (var node : bones.nodes.values()) {
            if (!ContactSpace.under(node, head)) continue;
            int side = FaceInteractionState.earSide(node.name);
            if (side == -1 && (left == null || FaceInteractionState.earSegment(node.name) > FaceInteractionState.earSegment(left.name)))
                left = node;
            if (side == 1 && (right == null || FaceInteractionState.earSegment(node.name) > FaceInteractionState.earSegment(right.name)))
                right = node;
        }
        leftEar = left;
        rightEar = right;
        arms = new Arm[]{arm("Left"), arm("Right")};
        Node spine = find("UpperBody", "Chest", "chest");
        upperSpine = spine != null && ContactSpace.under(spine, find("UpBody")) && ContactSpace.under(head, spine) ? spine : null;
        var extra = new ArrayList<Node>();
        if (upperSpine != null) extra.add(upperSpine);
        for (var n : bones.nodes.values()) {
            if (!ContactSpace.under(n, head) || !n.hasMesh || n == head) continue;
            String key = n.name.toLowerCase(Locale.ROOT);
            if (n == leftEar || n == rightEar || (key.contains("hair") && !key.equals("hair") && !key.startsWith("base"))
                    || key.contains("ponytail") || key.contains("发梢") || key.contains("辫")) extra.add(n);
        }
        secondary = extra.toArray(Node[]::new);
        swayBase = new Vector3f[secondary.length];
        Arrays.setAll(swayBase, i -> new Vector3f());
        hairGain = new float[secondary.length];
        for (int i = 0; i < secondary.length; i++) {
            var parent = secondary[i].parent;
            hairGain[i] = parent != null && parent.hasMesh && parent.name.toLowerCase(Locale.ROOT).contains("hair") ? .32f : .56f;
        }
        armLoads = new ArmLoadMotion(bones, space, solver,
                new Arm[]{impactArm(arms[0], "Left"), impactArm(arms[1], "Right")}, endpoints);
        var list = new ArrayList<Tail>();
        for (var group : bones.tails.groups()) {
            Node[] segments = group.chain().stream().map(bones.nodes::get).filter(Objects::nonNull).toArray(Node[]::new);
            if (segments.length > 0)
                list.add(new Tail(group.id(), segments, new boolean[segments.length], new TailContact(segments)));
        }
        tails = list.toArray(Tail[]::new);
        plan = new ContactPlan(tails.length);
    }

    private Node find(String... keys) {
        for (var k : keys) {
            var n = bones.nodes.get(k);
            if (n != null) return n;
        }
        return null;
    }

    /**
     * 先移动真实的共有髋，再让腿部求解器读取新的髋位置。根节点和实体坐标不参与写入。
     */
    boolean shiftPelvis(EntityMaid maid, float right, float forward) {
        if (pelvis == null || unavailable || space.entityOrigin == null || !space.update(pelvis)) return false;
        if ((ProtectedExpressionBones.channels(maid, pelvis.name) & ProtectedExpressionBones.POSITION) != 0)
            return false;
        double yaw = Math.toRadians(CollisionContacts.bodyYaw(maid));
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        toward.set((float) (-cos * right - sin * forward), 0, (float) (-sin * right + cos * forward));
        inverse.set(pelvis.parent == null ? space.root : pelvis.parent.world).invert().transformDirection(toward);
        pelvis.pose.position(pelvisBase);
        pelvis.pose.offset(toward, angles);
        angles.add(pelvisBase);
        if (!angles.isFinite()) return false;
        pelvisShifted = true;
        pelvis.pose.move(angles);
        space.invalidate(pelvis);
        return true;
    }

    void restorePelvis() {
        // 耳廓的惯性在外力约束之前写入，须等外力与尾链恢复后再回到原始动画。
        for (int i = swaying.length() - 1; i >= 0; i = swaying.previousSetBit(i - 1))
            secondary[i].pose.rotate(swayBase[i]);
        swaying.clear();
        if (beltTurned) {
            for (int i = 0; i < beltChain.length; i++) beltChain[i].pose.rotate(beltBase[i]);
            beltTurned = false;
            space.invalidate();
        }
        if (pelvisShifted) {
            pelvis.pose.move(pelvisBase);
            pelvisShifted = false;
            space.invalidate();
        }
    }

    /**
     * 只旋转与上身分支独立的下腰。双腿在各自髋点抵消父级转角，留下自然的承重高差。
     */
    void tiltPelvis(EntityMaid maid, float roll, float pitch) {
        float magnitude = (float) Math.hypot(roll, pitch);
        if (beltChain == null || unavailable || magnitude < .0001f || maid.isSleeping()) return;
        for (var node : beltChain) {
            if (!space.update(node) || (ProtectedExpressionBones.channels(maid, node.name) & ProtectedExpressionBones.ROTATION) != 0)
                return;
        }
        double rad = Math.toRadians(CollisionContacts.bodyYaw(maid));
        float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
        float ax = (-sin * roll + cos * pitch) / magnitude, az = (cos * roll + sin * pitch) / magnitude;
        for (int i = 0; i < beltChain.length; i++) beltChain[i].pose.rotation(beltBase[i]);
        beltTurned = true;
        for (int i = 0; i < beltChain.length; i++) {
            Node node = beltChain[i];
            if (!space.update(node)) return;
            var parent = node.parent == null ? space.root : node.parent.world;
            inverse.set(parent).invert().transformDirection(axis.set(ax, 0, az)).normalize();
            if (parent.determinant3x3() < 0) axis.negate();
            var before = beltBase[i];
            initial.rotationZYX(before.z, before.y, before.x);
            turn.rotationAxis(i == 0 ? magnitude : -magnitude, axis).mul(initial);
            CollisionTailRig.eulerNear(turn.normalize(), before, angles);
            if (!angles.isFinite()) return;
            node.pose.rotate(angles);
            space.invalidate(node);
        }
    }

    /**
     * 只叠加独立胸节与头下实际可见的发梢、耳廓，保留作者的基础摆动和主动转头。
     */
    void sway(EntityMaid maid, SuspensionMotion motion, float partial) {
        if (unavailable || space.entityOrigin == null || maid.isSleeping()) return;
        var lag = motion.trailing(partial);
        var drift = motion.drift(partial);
        double yaw = Math.toRadians(CollisionContacts.bodyYaw(maid));
        space.invalidate();
        for (int i = 0; i < secondary.length; i++) {
            var n = secondary[i];
            if (!space.update(n) || ContactSpace.protectedRotation(maid, n)) continue;
            if (n == upperSpine) {
                axis.set((float) Math.cos(yaw), 0, (float) Math.sin(yaw)).mul(motion.curve(partial));
            } else if (n == leftEar || n == rightEar) {
                float side = n == leftEar ? 1 : -1;
                if (motion.struggle.heldEar(n == leftEar)) continue;
                axis.set((float) (.48 * drift.z + side * .16 * lag.y) + .14f * motion.struggle.nod(partial), 0,
                        (float) (-.48 * drift.x + .13 * side * lag.y) + .12f * side * motion.struggle.twist(partial));
            } else {
                axis.set((float) (-lag.z + .18 * drift.z) - .22f * motion.struggle.twist(partial), 0,
                        (float) (lag.x - .18 * drift.x) + .31f * motion.struggle.nod(partial)).mul(hairGain[i]);
            }
            float amount = axis.length();
            if (!Float.isFinite(amount) || amount < .0001f) continue;
            var parent = n.parent == null ? space.root : n.parent.world;
            inverse.set(parent).invert().transformDirection(axis).normalize();
            if (parent.determinant3x3() < 0) axis.negate();
            var before = swayBase[i];
            n.pose.rotation(before);
            initial.rotationZYX(before.z, before.y, before.x);
            turn.rotationAxis(Math.min(.42f, amount), axis).mul(initial);
            CollisionTailRig.eulerNear(turn.normalize(), before, angles);
            if (!angles.isFinite()) continue;
            swaying.set(i);
            n.pose.rotate(angles);
            space.invalidate(n);
        }
    }

    private Arm arm(String side) {
        Node upper = find(side + "Arm", "arm" + side), lower = find(side + "ForeArm", side + "LowerArm", "foreArm" + side);
        Node hand = find(side + "Hand", "hand" + side);
        if (upper == null) return null;
        if (hand != null && ContactSpace.under(hand, upper)) {
            var meshes = bones.nodes.values().stream().filter(n -> n.hasMesh && ContactSpace.under(n, hand)).toArray(Node[]::new);
            return new Arm(upper, ContactSpace.under(hand, lower) && ContactSpace.under(lower, upper) ? lower : null, hand, new Vector3f(hand.pivot), meshes);
        }
        Node endBone = lower != null && ContactSpace.under(lower, upper) && !lower.boxes.isEmpty() ? lower : upper;
        // 原生单段手臂由实际方块远端的面中心提供掌部，不假造前臂或关节长度。
        if (endBone.boxes.isEmpty()) return null;
        Vector3f extreme = null;
        float length = 0;
        for (var box : endBone.boxes) {
            for (int axis = 0; axis < 3; axis++)
                for (int sign = 0; sign < 2; sign++) {
                    var v = new Vector3f(box.min()).add(box.max()).mul(.5f);
                    v.setComponent(axis, (sign == 0 ? box.min() : box.max()).get(axis));
                    float dist = v.distanceSquared(endBone.pivot);
                    if (dist > length) {
                        extreme = v;
                        length = dist;
                    }
                }
        }
        return extreme == null ? null : new Arm(upper, endBone == upper ? null : endBone, endBone, extreme, NO_MESH);
    }

    private Arm impactArm(Arm arm, String side) {
        if (arm == null) return null;
        Node carrier = arm.hand;
        if (arm.lower != null && arm.lower.palm != null && (carrier == arm.lower
                || arm.lower.palm.coversWrist(carrier.pivot.x * 16, carrier.pivot.y * 16, carrier.pivot.z * 16, carrier.palm)))
            carrier = arm.lower;
        var palm = carrier.palm;
        if (palm == null && arm.lower != null) {
            var distal = PalmGeometry.distal(bones.nodes, side, arm.upper, arm.lower);
            if (distal != null) {
                carrier = distal.bone();
                palm = distal.point();
                return new Arm(arm.upper, arm.lower, carrier, new Vector3f(palm.x(), palm.y(), palm.z()).div(16),
                        carrier == arm.lower ? NO_MESH : new Node[]{carrier});
            }
        }
        if (palm == null) return arm;
        // 只把区域推拉绑定到掌块材质，牵手仍使用原本的交互定位点。
        var point = new Vector3f(palm.x(), palm.y(), palm.z()).div(16);
        return new Arm(arm.upper, arm.lower, carrier, point, carrier == arm.lower ? NO_MESH : arm.palmMeshes);
    }

    /** 酒狐睡姿切换拳掌时会把一套手掌缩到零。两者相距不足四分之一像素时使用共同的前臂锚点。 */
    private Arm blanketArm(Arm original, String side) {
        var arm = impactArm(original, side);
        if (arm == null || arm.lower == null || arm.hand.parent != arm.lower) return arm;
        var fist = find(side.toLowerCase(Locale.ROOT) + "fist", side + "Fist", side + "quan");
        if (fist == null || fist.parent != arm.lower || !fist.hasMesh
                || fist.pivot.distanceSquared(arm.hand.pivot) > 1f / (64 * 64)) return arm;
        return new Arm(arm.upper, arm.lower, arm.lower, fist.pivot, NO_MESH);
    }

    public void capture(EntityMaid maid, PoseStack stack, float partial) {
        restore();
        unavailable = false;
        missingPlayerPalm = false;
        handPose = null;
        space.invalidate();
        tick = maid.level().getGameTime();
        double now = tick + (double) partial;
        if (hasSampleTime && (now - sampleTime > 3 || now < sampleTime - 1)) {
            for (var endpoint : endpoints) endpoint.forget();
            clearDiscovery();
        }
        sampleTime = now;
        hasSampleTime = true;
        for (var endpoint : endpoints) endpoint.touched = false;
        space.entityOrigin = maid.getPosition(partial);
        if (stack == null || !StandingHandRenderSpace.modelRelativeToWorld(stack.last().pose(), space.entityOrigin, space.root)) {
            unavailable = true;
            clearDiscovery();
            for (var endpoint : endpoints) endpoint.forget();
            return;
        }
        // 睡眠时只允许明确的拉被接触。蜷缩时手与尾偶然靠近不属于自摸接触。
        if (maid.isSleeping()) {
            tuck = BlanketSupport.hands(maid, partial);
            if (tuck != null) {
                if (tuck.tuck().reach() > .0001 && blanket == null)
                    blanket = new BlanketContact(blanketArm(arms[0], "Left"), blanketArm(arms[1], "Right"));
                if (tuck.kick().moving() && blanketLegs == null) blanketLegs = new BlanketLegContact(bones);
            }
            clearDiscovery();
            for (var endpoint : endpoints) endpoint.forget();
            return;
        }
        if (head != null && HandPairView.any() && HeartCircle.controls(maid)) {
            if (heart == null) {
                var body = find("UpperBody", "UpBody", "Chest", "Body", "body");
                heart = new HeartContact(bones, head, body);
            }
            heart.capture(maid, space.entityOrigin, partial);
            clearDiscovery();
            return;
        }
        var hold = StandingHandClient.state(maid.getUUID());
        boolean held = hold != null && hold.packet.phase() > 0 && hold.packet.maid().equals(maid.getUUID());
        var hit = GroomingClient.collisionHit(maid);
        var grab = FaceInteractionState.collisionGrab(maid.getId());
        boolean groom = GroomingSession.controls(maid);
        if (grab != FacePoseData.NONE) {
            Node ear = grab == FacePoseData.LEFT_EAR ? leftEar : grab == FacePoseData.RIGHT_EAR ? rightEar : null;
            Node tip = ear != null && ContactSpace.under(ear, head) && space.visible(ear) ? ear : head;
            if (tip != null && space.update(tip))
                anchor(ear == null ? Kind.FACE : Kind.EAR, tip, tip.pivot, head, null, null, null, .85f);
        }
        String brushGroup = null;
        if (hit != null) {
            var tip = bones.nodes.get(hit.surface().bone());
            if (tip != null && space.visible(tip)) {
                var binding = tailOf(tip);
                if (binding != null) brushGroup = binding.name;
                relative(hit.point(), sample);
                if (!hit.materialPoint(local)) inverse.set(tip.world).invert().transformPosition(sample, local);
                Constraint contact = binding != null ? tailAnchor(Kind.BRUSH, binding, tip, local, .91f)
                        : ContactSpace.under(tip, head) ? anchor(Kind.BRUSH, tip, local, head, null, null, null, .9f) : null;
                if (contact != null && contact.targetPoint.distanceSquared(sample) < .25f * .25f) {
                    contact.targetPoint.set(sample);
                }
            }
        }
        for (var tail : tails) {
            var id = maid.getUUID();
            boolean drag = TailInteractionState.ownsTailForCollision(maid.getId(), tail.name);
            if (tail.name.equals(brushGroup) && !drag) continue;
            int segment = groom ? GroomingGeometry.brushedSegment(id, tail.name) : -1;
            boolean brushed = groom && (segment >= 0 || GroomingGeometry.ownsTailForCollision(id, tail.name));
            if (!drag && !brushed) continue;
            var tip = tail.segments[segment >= 0 ? Math.min(segment, tail.segments.length - 1) : tail.segments.length - 1];
            if (!space.update(tip)) continue;
            Vec3 pointer = drag ? TailInteractionState.collisionGrabPoint(maid.getId(), tail.name) : null;
            if (pointer != null) {
                // 按下时命中一次，之后随原材质点移动。松手和更换投影时才重新选择。
                if (lastPointer != pointer) {
                    relative(pointer, sample);
                    pinnedSegment = nearest(tail, sample, Float.POSITIVE_INFINITY, false);
                    pinnedLocal.set(closest);
                    lastPointer = pointer;
                }
                if (pinnedSegment != null && ContactSpace.under(pinnedSegment, tail.segments[0]) && space.update(pinnedSegment)) {
                    Constraint c = tailAnchor(Kind.TAIL, tail, pinnedSegment, pinnedLocal, .84f);
                    Vec3 wanted = TailInteractionState.collisionGoal(maid.getId(), tail.name);
                    if (c != null && wanted != null) {
                        relative(wanted, sample);
                        toward.set(sample).sub(c.targetPoint);
                        if (toward.isFinite()) {
                            if (toward.lengthSquared() > .09f) toward.normalize(.30f);
                            c.targetPoint.fma(.65f, toward);
                        }
                    }
                    continue;
                }
            }
            if (!tip.boxes.isEmpty()) local.set(tip.boxes.get(0).min()).add(tip.boxes.get(0).max()).mul(.5f);
            else local.set(tip.pivot);
            tailAnchor(drag ? Kind.TAIL : Kind.BRUSH, tail, tip, local, .80f);
        }
        if (held) {
            source = hold.packet.session();
            sourceStart = 0;
            handPose = hold.hands;
            float grasp = StandingHandPose.contact(hold, partial);
            for (int i = 0; i < arms.length; i++) {
                var arm = arms[i];
                if (arm == null || !space.update(arm.upper) || !space.update(arm.hand)) continue;
                arm.upper.world.transformPosition(arm.upper.pivot, shoulder);
                arm.hand.world.transformPosition(arm.palm, end);
                float length = shoulder.distance(end);
                boolean rigid = arm.lower == null || !space.update(arm.lower);
                if (!rigid) {
                    arm.lower.world.transformPosition(arm.lower.pivot, elbow);
                    length = shoulder.distance(elbow) + elbow.distance(end);
                }
                Vec3 start = space.entityOrigin.add(shoulder.x, shoulder.y, shoulder.z);
                Vec3 natural = space.entityOrigin.add(end.x, end.y, end.z);
                Vec3 meet = handPose.maidGoal(hold, i == 0, start, length, natural, rigid, partial);
                if (meet == null) {
                    missingPlayerPalm = true;
                    continue;
                }
                var c = anchor(Kind.HOLD, arm.hand, arm.palm, null, arm.upper, arm.lower, null, 1);
                if (c == null) continue;
                relative(natural.lerp(meet, grasp), c.targetPoint);
                if (!rigid && c.arm != null && solver.readChain(c)) {
                    // 正面牵手让肘部稍向外下方，避免腕点移动时肘面翻转。
                    double yaw = Math.toRadians(hold.packet.yaw() + 180);
                    double sign = i == 0 ? 1 : -1;
                    axis.set((float) (sign * .52 * Math.cos(yaw) + .2 * Math.sin(yaw)), -1,
                            (float) (sign * .52 * Math.sin(yaw) - .2 * Math.cos(yaw)));
                    solver.parentInverse.transformDirection(axis).normalize();
                    if (c.arm.pole.lengthSquared() < .1f) c.arm.pole.set(axis);
                    else c.arm.pole.lerp(axis, grasp).normalize();
                }
            }
            clearDiscovery();
        } else if (!groom && grab == FacePoseData.NONE && !TailInteractionState.isInteractionActive(maid.getId())) {
            String key = MaidAnimationData.activeAction(maid);
            if (key != null && !key.isEmpty()) {
                source = key;
                sourceStart = MaidAnimationData.activeStart(maid);
                selfContacts(key);
            } else clearDiscovery();
        } else clearDiscovery();
        for (int side = 0; side < arms.length; side++) {
            var endpoint = endpoints[side];
            if (endpoint.touched) continue;
            endpoint.release(now);
            var arm = arms[side];
            float fade = endpoint.remaining(now);
            if (fade <= 0 || arm == null || !space.visible(arm.hand)) continue;
            var c = anchor(Kind.RELEASE, arm.hand, arm.palm, null, arm.upper, arm.lower, null, fade);
            if (c != null) c.arm = endpoint;
        }
        source = null;
    }

    private void clearDiscovery() {
        if (discoveryStart == Long.MIN_VALUE) return;
        discoveryStart = Long.MIN_VALUE;
        Arrays.fill(cachedTails, null);
        Arrays.fill(cachedTargets, null);
        Arrays.fill(nextSearch, Long.MIN_VALUE);
    }

    void applyArmLoads(EntityMaid maid, LimbImpactState physics, float partial) {
        if (!unavailable && space.entityOrigin != null)
            armLoads.apply(maid, physics, partial, tick, sampleTime, handPose != null);
    }

    private void relative(Vec3 world, Vector3f out) {
        out.set((float) (world.x - space.entityOrigin.x), (float) (world.y - space.entityOrigin.y), (float) (world.z - space.entityOrigin.z));
    }

    private Tail tailOf(Node n) {
        for (int k = 0; n != null && k < 64; n = n.parent, k++) {
            var binding = bones.tails.bindings().get(n.name);
            if (binding != null) for (var tail : tails) if (tail.name.equals(binding.tailId())) return tail;
        }
        return null;
    }

    private Constraint tailAnchor(Kind kind, Tail tail, Node tip, Vector3f point, float w) {
        var upper = tail.segments[0];
        var lower = tip;
        if (!ContactSpace.under(tip, upper)) return null;
        var parent = tip.parent;
        if (parent != null && ContactSpace.under(parent, upper) && point.distanceSquared(tip.pivot) < .001f)
            lower = parent;
        Constraint c = anchor(kind, tip, point, null, upper, lower == upper ? null : lower, tail.name, w);
        if (c != null) c.chain = tail.correction;
        return c;
    }

    private Constraint anchor(Kind kind, Node tip, Vector3f point, Node shift, Node upper, Node lower, String tail, float w) {
        // 对同一末端或同一写入关节只保留最高优先级。左右两手只读同一尾毛不会相互排斥。
        var c = plan.reserve(kind, tip, point, shift, upper, lower, tail, w);
        if (c == null) return null;
        if (kind == Kind.HOLD || kind == Kind.SELF) for (int i = 0; i < arms.length; i++) {
            if (arms[i] == null || arms[i].upper != upper) continue;
            var endpoint = endpoints[i];
            endpoint.bind(kind == Kind.HOLD ? EndEffectorConstraint.Target.PLAYER_HAND : EndEffectorConstraint.Target.TAIL_CONTACT, source, sourceStart, w);
            c.arm = endpoint;
            if (solver.readChain(c)) endpoint.samplePole(solver.shoulder, solver.elbow, solver.wrist, axis, bend);
            break;
        }
        return c;
    }

    private void selfContacts(String key) {
        boolean changed = !key.equals(trackKey);
        if (changed || sourceStart != discoveryStart) {
            clearDiscovery();
            discoveryStart = sourceStart;
        }
        if (changed) {
            trackKey = key;
            for (int i = 0; i < arms.length; i++) {
                var arm = arms[i];
                armTracks[i] = arm != null && (animated(key, arm.upper) || animated(key, arm.lower) || animated(key, arm.hand));
            }
            for (var tail : tails) {
                boolean keyed = false;
                for (int i = 0; i < tail.segments.length; i++) {
                    keyed |= animated(key, tail.segments[i]);
                    tail.tracked[i] = keyed;
                }
            }
        }
        for (int i = 0; i < arms.length; i++) {
            var arm = arms[i];
            if (!armTracks[i] || !space.update(arm.hand)) continue;
            arm.hand.world.transformPosition(arm.palm, palm);
            Tail selected = cachedTails[i];
            Node target = cachedTargets[i];
            float best = target == null ? Float.POSITIVE_INFINITY : distanceToBoxes(target, palm);
            // 稳定接触只重投影命中段；跨过边界或脱手后再间隔探测其他可见尾段。
            if (best > TOUCH_DISTANCE * TOUCH_DISTANCE || (hasSampleTime && tick >= nextSearch[i] && best > .055f * .055f)) {
                selected = null;
                target = null;
                if (!hasSampleTime || tick >= nextSearch[i]) {
                    nextSearch[i] = tick + 2;
                    best = TOUCH_DISTANCE * TOUCH_DISTANCE;
                    for (var tail : tails) {
                        Node near = nearest(tail, palm, best, true);
                        if (near == null) continue;
                        near.world.transformPosition(closest, sample);
                        best = sample.distanceSquared(palm);
                        selected = tail;
                        target = near;
                    }
                }
                cachedTails[i] = selected;
                cachedTargets[i] = target;
            }
            if (target == null) continue;
            var c = anchor(Kind.SELF, arm.hand, arm.palm, null, arm.upper, arm.lower, selected.name, .9f);
            if (c != null) {
                c.target = target;
                // 保留作者原来手掌与尾毛的间隔，即便掌心落在方块里面也不会吸到外表面。
                inverse.set(target.world).invert().transformPosition(palm, c.targetPoint);
            }
        }
    }

    private float distanceToBoxes(Node n, Vector3f point) {
        if (!space.visible(n)) return Float.POSITIVE_INFINITY;
        inverse.set(n.world).invert().transformPosition(point, local);
        float distance = Float.POSITIVE_INFINITY;
        for (int k = 0; k < n.boxes.size(); k++) {
            n.boxes.get(k).closest(local, toward);
            n.world.transformPosition(toward, origin);
            distance = Math.min(distance, origin.distanceSquared(point));
        }
        return distance;
    }

    private static boolean animated(String key, Node n) {
        return n != null && (ProtectedExpressionBones.actionChannels(key, n.name) & (ProtectedExpressionBones.ROTATION | ProtectedExpressionBones.POSITION)) != 0;
    }

    private Node nearest(Tail tail, Vector3f point, float best, boolean tracked) {
        Node found = null;
        for (int i = 0; i < tail.segments.length; i++) {
            var n = tail.segments[i];
            if ((tracked && !tail.tracked[i]) || n.boxes.isEmpty() || !space.visible(n)) continue;
            inverse.set(n.world).invert().transformPosition(point, local);
            for (int k = 0; k < n.boxes.size(); k++) {
                n.boxes.get(k).closest(local, toward);
                n.world.transformPosition(toward, origin);
                float distance = origin.distanceSquared(point);
                if (distance < best) {
                    best = distance;
                    closest.set(toward);
                    found = n;
                }
            }
        }
        return found;
    }

    public void solve() {
        if (unavailable) return;
        if (tuck != null) {
            if (tuck.kick().moving()) blanketLegs.solve(space, solver, tuck);
            if (tuck.tuck().reach() > .0001) blanket.solve(space, solver, tuck);
        } else if (heart != null && heart.active()) heart.solve(space, solver, tick);
        else if (plan.size() > 0) solver.solve(this, plan, handPose, tick);
    }

    public void restore() {
        if (tuck != null) {
            if (blanket != null) blanket.restore();
            if (blanketLegs != null) blanketLegs.restore();
            tuck = null;
        }
        if (heart != null) heart.restore();
        plan.restore();
        armLoads.restore();
        space.entityOrigin = null;
        space.invalidate();
    }

    public boolean holdsTail(String group) {
        return plan.holdsTail(group);
    }

    public int selfSegment(String group) {
        return plan.selfSegment(group, bones);
    }

    public void rememberFinal() {
        plan.rememberFinal();
    }

    public String lateWrite() {
        return plan.lateWrite();
    }

    boolean headPinned() {
        return heart != null && heart.active() || plan.headPinned(head);
    }

    int constraintMask() {
        return plan.constraintMask(unavailable);
    }

    static String constraintNames(int mask) {
        return ContactPlan.constraintNames(mask);
    }

    public String activeSummary() {
        return plan.activeSummary(unavailable, missingPlayerPalm);
    }

    public Vec3 primaryTarget() {
        return plan.primaryTarget(space.entityOrigin);
    }
}
