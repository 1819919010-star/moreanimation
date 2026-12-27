package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
import com.github.JumDa5he.moreanimation.hand.client.HandPairView;
import com.github.JumDa5he.moreanimation.collision.client.HandLinkIk;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/** 每段牵手独立保存两对手。女仆先根据双方臂长确定接触点，玩家只追随本次真实掌心。 */
public final class StandingHandPose {
    public interface Joint {
        ILocationBone bone();
        String name();
        Vector3f bind();
        void rotation(Vector3f rotation);
    }

    private record Shoulder(Vec3 at, double reach, long time) {}
    private record Palm(Vec3 at, long time) {}
    private final Shoulder[] shoulders = new Shoulder[2];
    private final Palm[] palms = new Palm[2];
    private final HandLinkIk ik = new HandLinkIk();

    /** 两侧均按玩家左右编号，女仆面对玩家，配对时左右交换。 */
    public void measure(boolean playerLeft, Vec3 shoulder, double length, long tick) {
        if (length >= .08 && length <= 2.5)
            shoulders[playerLeft ? 0 : 1] = new Shoulder(shoulder, length, tick);
    }

    public void recordMaid(boolean maidLeft, Vec3 at, long tick) {
        palms[maidLeft ? 1 : 0] = new Palm(at, tick);
    }

    public Vec3 maidGoal(StandingHandClient.State s, boolean maidLeft, Vec3 shoulder, double length,
                         Vec3 natural, boolean rigid, float partial) {
        var level = Minecraft.getInstance().level;
        if (level == null || length < .04 || length > 2.5) return null;
        var player = level.getPlayerByUUID(s.packet.player());
        if (player == null) return null;
        Vec3 forward = HandLinkIk.forward(s.packet.yaw());
        var sample = shoulders[maidLeft ? 1 : 0];
        boolean fresh = sample != null && Math.abs(level.getGameTime() - sample.time) <= 3;
        double side = maidLeft ? -.345 : .345;
        Vec3 other = fresh ? sample.at : player.getPosition(partial).add(forward.z * side, 1.29, -forward.x * side);
        return HandLinkIk.meet(other, fresh ? sample.reach : .586, shoulder, length, natural,
                forward, !maidLeft, rigid);
    }

    public Vec3 target(boolean playerLeft, long now, Vec3 toward) {
        Palm sample = palms[playerLeft ? 0 : 1];
        if (sample == null || Math.abs(now - sample.time) > 3) return null;
        return sample.at.subtract(toward.x * .032, toward.y * .032, toward.z * .032);
    }

    public HandLinkIk.Solution solve(Vec3 shoulder, Vec3 target, double upper, double lower,
                                     Vec3 forward, boolean left) {
        return ik.solve(shoulder, target, upper, lower, forward, left);
    }

    /** 在原有开始和结束动画上渐入、渐出，保持阶段不重启计时。 */
    public static float contact(StandingHandClient.State s, float partial) {
        double t = StandingHandClient.seconds(s, partial);
        float blend = switch (s.packet.phase()) {
            case 1 -> (float)((t - .24) / 1.17);
            case 2 -> 1;
            case 3 -> (float)(1 - t / .86);
            default -> 0;
        };
        blend = Mth.clamp(blend, 0, 1);
        return blend * blend * (3 - 2 * blend);
    }

    /** 支持 YSM 的玩家轨道，保留动作原本的手腕朝向和起落节奏。 */
    public static void player(LivingEntity e, List<Joint> joints, List<? extends ILocationBone> left,
                              List<? extends ILocationBone> right, PoseStack root, float partial) {
        var s = StandingHandClient.state(e.getUUID());
        if (!StandingHandRenderSpace.worldPass()) return;
        if (s == null && e instanceof net.minecraft.world.entity.player.Player player) {
            var gesture = HandPairView.get(player);
            if (gesture == null) return;
            if (gesture.arms.work == null) gesture.arms.work = new PlayerArm();
            var frame = gesture.frame(player, partial);
            gesture.arms.align(null, frame, left, joints, true, root, partial, e.level().getGameTime());
            gesture.arms.align(null, frame, right, joints, false, root, partial, e.level().getGameTime());
            return;
        }
        if (s == null || s.packet.phase() < 1) return;
        if (s.hands.work == null) s.hands.work = new PlayerArm();
        var arm = s.hands.work;
        var clip = StandingHandClient.playerClip(s);
        if (clip != null) {
            float weight = StandingHandClient.weight(s, partial);
            double time = StandingHandClient.seconds(s, partial);
            if (clip.loop && clip.length > 0) time %= clip.length;
            for (int i = 0; i < clip.channels.size(); i++) {
                var channel = clip.channels.get(i);
                if (channel.offset() != 0) continue;
                for (int k = 0; k < joints.size(); k++) {
                    var j = joints.get(k);
                    if (!j.name().equals(channel.bone())) continue;
                    var a = arm.values;
                    channel.sampleInto(time, a);
                    var v = j.bind().add((float) -Math.toRadians(a[0]), (float) -Math.toRadians(a[1]), (float) Math.toRadians(a[2]));
                    var blended = rotation(j, arm.rotation).slerp(arm.change.rotationZYX(v.z, v.y, v.x), weight);
                    j.rotation(BoneAngles.zyx(blended, arm.angles));
                }
            }
        }
        s.hands.align(s, null, left, joints, true, root, partial, e.level().getGameTime());
        s.hands.align(s, null, right, joints, false, root, partial, e.level().getGameTime());
    }

    private static Quaternionf rotation(Joint j, Quaternionf output) {
        var b = j.bone();
        return output.rotationZYX(b.getRotationZ(), b.getRotationY(), b.getRotationX());
    }

    private PlayerArm work;

    /** 从根到腕只遍历一次。肩膀转动后只更新手臂链，肘部求解读取更新后的掌心。 */
    private static final class PlayerArm {
        final float[] values = new float[3];
        final Matrix4f matrix = new Matrix4f();
        final Vector3f angles = new Vector3f(), from = new Vector3f(), to = new Vector3f();
        final Quaternionf rotation = new Quaternionf(), change = new Quaternionf();
        final Matrix4f shoulderParent = new Matrix4f(), elbowParent = new Matrix4f(), inverse = new Matrix4f();
        final Vector3f pivot = new Vector3f();
        Vec3 shoulder, elbow, wrist;

        void sample(List<? extends ILocationBone> chain, int arm, int fore, int hand, PoseStack root, boolean afterTurn) {
            matrix.set(afterTurn ? shoulderParent : root.last().pose());
            for (int i = afterTurn ? arm : 0; i <= hand; i++) {
                var bone = chain.get(i);
                if (i == arm && !afterTurn) shoulderParent.set(matrix);
                if (i == fore) elbowParent.set(matrix);
                append(matrix, bone, rotation);
                if (i == arm && !afterTurn) shoulder = world(bone, matrix);
                if (i == fore) elbow = world(bone, matrix);
                if (i == hand) wrist = world(bone, matrix);
            }
        }

        private Vec3 world(ILocationBone bone, Matrix4f matrix) {
            pivot.set(bone.getPivotX(), bone.getPivotY(), bone.getPivotZ()).div(16);
            return StandingHandRenderSpace.world(matrix.transformPosition(pivot));
        }
    }

    /** 只求掌心位置，按本体 RenderUtils 的顺序变换位置矩阵，省去法线矩阵和临时四元数。 */
    static void append(Matrix4f m, ILocationBone bone, Quaternionf rotation) {
        float px = bone.getPivotX() / 16, py = bone.getPivotY() / 16, pz = bone.getPivotZ() / 16;
        m.translate(-bone.getPositionX() / 16, bone.getPositionY() / 16, bone.getPositionZ() / 16);
        m.translate(px, py, pz);
        float x = bone.getRotationX(), y = bone.getRotationY(), z = bone.getRotationZ();
        if (x != 0 || y != 0 || z != 0) m.rotate(rotation.identity().rotateZYX(z, y, x));
        m.scale(bone.getScaleX(), bone.getScaleY(), bone.getScaleZ());
        m.translate(-px, -py, -pz);
    }

    private static Joint named(List<Joint> joints, String name) {
        for (int i = 0; i < joints.size(); i++) {
            var joint = joints.get(i);
            if (joint.name().equalsIgnoreCase(name)) return joint;
        }
        return null;
    }

    private void align(StandingHandClient.State s, HandPairView.Frame pair,
                       List<? extends ILocationBone> chain, List<Joint> joints,
                       boolean left, PoseStack root, float partial, long now) {
        var arm = named(joints, left ? "LeftArm" : "RightArm");
        var forearm = named(joints, left ? "LeftForeArm" : "RightForeArm");
        if (forearm == null) forearm = named(joints, left ? "LeftLowerArm" : "RightLowerArm");
        var hand = named(joints, left ? "LeftHand" : "RightHand");
        if (arm == null || forearm == null || hand == null) return;
        int a = chain.indexOf(arm.bone()), b = chain.indexOf(forearm.bone()), c = chain.indexOf(hand.bone());
        if (a < 0 || b <= a || c <= b) return;
        work.sample(chain, a, b, c, root, false);
        Vec3 shoulder = work.shoulder, elbow = work.elbow, wrist = work.wrist;
        double upper = shoulder.distanceTo(elbow), lower = elbow.distanceTo(wrist);
        if (pair == null) measure(left, shoulder, upper + lower, now);
        var forward = pair == null ? HandLinkIk.forward(s.packet.yaw()) : pair.forward();
        var goal = pair == null ? target(left, now, forward) : pair.wrist(left);
        float weight = pair == null ? contact(s, partial) : 1;
        if (goal == null || weight <= 0) return;
        var result = ik.solve(shoulder, goal, upper, lower, forward, left);
        if (result == null) return;
        rotate(arm, work.shoulderParent, shoulder, elbow, result.elbow(), weight);
        work.sample(chain, a, b, c, root, true);
        rotate(forearm, work.elbowParent, work.elbow, work.wrist, result.palm(), weight);
    }

    /** 只旋转父空间内的骨轴，不把相机坐标写入模型，也不改变骨长。 */
    private void rotate(Joint joint, Matrix4f parent, Vec3 start, Vec3 end, Vec3 goal, float weight) {
        if (!parent.isFinite() || Math.abs(parent.determinant3x3()) < 1.e-7) return;
        var origin = StandingHandRenderSpace.rendered(start, work.pivot);
        var inverse = parent.invert(work.inverse);
        var from = inverse.transformDirection(StandingHandRenderSpace.rendered(end, work.from).sub(origin));
        var to = inverse.transformDirection(StandingHandRenderSpace.rendered(goal, work.to).sub(origin));
        if (from.lengthSquared() < 1.e-8f || to.lengthSquared() < 1.e-8f) return;
        var change = work.change.rotationTo(from.normalize(), to.normalize());
        work.rotation.identity().slerp(change, weight);
        var angles = BoneAngles.zyx(work.rotation.mul(rotation(joint, change)), work.angles);
        if (angles.isFinite()) joint.rotation(angles);
    }
}
