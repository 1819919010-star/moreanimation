package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
import com.github.JumDa5he.moreanimation.client.TailStepClient;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmAnimationClip;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmClipLibrary;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;

/** 原生女仆的头、手脚常与身体平级，且没有独立的肘和膝。按相同时间轴将共用片段投到实际骨架。 */
final class BedrockInteractionPose {
    private static final Map<Object, BedrockInteractionPose> DRAWING = new IdentityHashMap<>();
    private static final ArrayDeque<BedrockInteractionPose> POOL = new ArrayDeque<>();
    private static final float DEG = Mth.DEG_TO_RAD;

    private static final class Saved {
        private BedrockPart part;
        private float x, y, z, rx, ry, rz;

        void take(BedrockPart bone) {
            part = bone;
            x = bone.x;
            y = bone.y;
            z = bone.z;
            rx = bone.xRot;
            ry = bone.yRot;
            rz = bone.zRot;
        }

        void restore() {
            part.x = x;
            part.y = y;
            part.z = z;
            part.xRot = rx;
            part.yRot = ry;
            part.zRot = rz;
            part = null;
        }
    }

    // 一次绘制最多借用身体、头、两臂、两腿及压痕到尾根的连续骨节。模型与实体均不跨帧持有。
    private final Saved[] saved = new Saved[6 + TailPin.MAX_SEGMENTS];
    private int size;
    private final Vector3f shift = new Vector3f(), turn = new Vector3f();
    private final Vector3f upper = new Vector3f(), head = new Vector3f(), spine = new Vector3f();
    private final Vector3f left = new Vector3f(), right = new Vector3f();
    private final Vector3f leftElbow = new Vector3f(), rightElbow = new Vector3f();
    private final Vector3f leftLeg = new Vector3f(), rightLeg = new Vector3f();
    private final Vector3f offset = new Vector3f();
    private final Quaternionf torso = new Quaternionf(), basis = new Quaternionf();
    private final float[] values = new float[3];
    private boolean arms, legs;

    private BedrockInteractionPose() {
        for (int i = 0; i < saved.length; i++) saved[i] = new Saved();
    }

    static void apply(EntityMaid maid, BedrockModel<?> model, PoseStack stack, float partial) {
        String id = MaidAnimationData.activeAction(maid);
        if (id == null || id.isEmpty()) return;
        boolean step = ActionCatalog.has(id, ActionCatalog.Trait.TAIL_STEP);
        if (!step && !ActionCatalog.has(id, ActionCatalog.Trait.FLICK_REACTION)) return;
        var clip = YsmClipLibrary.get(id);
        if (clip == null || !(clip.length > 0)) return;
        double elapsed = Math.max(0, (maid.level().getGameTime() - MaidAnimationData.activeStart(maid) + partial) / 20.0);
        double at = MaidAnimationData.isLoopingAction(maid, id) ? elapsed % clip.length : Math.min(elapsed, clip.length);
        var pose = POOL.isEmpty() ? new BedrockInteractionPose() : POOL.removeLast();
        var previous = DRAWING.put(model, pose);
        if (previous != null) previous.release();
        pose.sample(clip, at);
        float entry = "tail_step".equals(id) ? (float) Mth.smoothstep(Math.min(1, at / .4)) : 1;
        pose.place(model.getModelMap(), stack, step, maid.isMaidInSittingPose(), entry, "flick_rub".equals(id));
    }

    private void sample(YsmAnimationClip clip, double time) {
        shift.zero();
        turn.zero();
        upper.zero();
        head.zero();
        spine.zero();
        left.zero();
        right.zero();
        leftElbow.zero();
        rightElbow.zero();
        leftLeg.zero();
        rightLeg.zero();
        arms = legs = false;
        for (var channel : clip.channels) {
            Vector3f target = switch (channel.bone()) {
                case "MAllbody", "MAllBody" -> channel.offset() == 3 ? shift : turn;
                case "UpBody" -> spine;
                case "UpperBody" -> upper;
                case "Head" -> head;
                case "LeftArm" -> left;
                case "RightArm" -> right;
                case "LeftForeArm" -> leftElbow;
                case "RightForeArm" -> rightElbow;
                case "LeftLeg" -> leftLeg;
                case "RightLeg" -> rightLeg;
                default -> null;
            };
            if (target == null || (channel.offset() != 0 && target != shift)) continue;
            channel.sampleInto(time, values);
            target.set(values);
            if (target != shift) target.mul(DEG);
            if (target == left || target == right) arms = true;
            if (target == leftLeg || target == rightLeg) legs = true;
        }
    }

    private void place(Map<String, BedrockPart> parts, PoseStack stack, boolean step, boolean seated,
                       float entry, boolean rubbing) {
        var body = parts.get("body");
        var face = parts.get("head");
        var thigh = parts.get("legRight");
        float hip = thigh == null || thigh.parent != null ? 9 : Mth.clamp(24 - thigh.y, 3, 24);
        float down = Mth.clamp(-shift.y / (step ? 14.07f : 16), 0, 1);
        if (legs) {
            // 腿为单节时以本体坐高为基准。收腿和下沉同时进行，已坐下时只保留起伏。
            float drop = step ? hip * .53f : hip * .61f;
            float height = seated ? (step ? (down - 1) * drop : down * hip * .08f) : down * drop;
            float scale = hip / 18.95f;
            stack.translate(-shift.x * scale * entry / 16, height * entry / 16, Mth.clamp(shift.z * scale / 16, -.32f, .32f) * entry);
            if (turn.y != 0) stack.mulPose(Axis.YP.rotation(turn.y));
            float fold = !step && seated ? down : entry;
            float level = !step && seated ? 1 : down;
            leg(parts.get("legLeft"), leftLeg, level, fold, step);
            leg(thigh, rightLeg, level, fold, step);
        }
        upper.add(spine);
        upper.x = Mth.clamp(upper.x, -.8f, .8f);
        upper.y = Mth.clamp(upper.y, -1, 1);
        upper.z = Mth.clamp(upper.z, -.65f, .65f);
        if (body != null) {
            saved[size++].take(body);
            body.xRot = upper.x;
            body.yRot = upper.y;
            body.zRot = upper.z;
        }
        torso.rotationZYX(upper.z, upper.y, upper.x);
        limb(body, face, head, null);
        if (arms) {
            limb(body, parts.get("armLeft"), left, leftElbow);
            var arm = parts.get("armRight");
            limb(body, arm, right, rightElbow);
            if (rubbing && face != null && arm != null && face.parent == arm.parent) rub(face, arm);
        }
    }

    private void leg(BedrockPart part, Vector3f rotation, float down, float fold, boolean step) {
        if (part == null || fold == 0) return;
        saved[size++].take(part);
        // 摔倒后原片的大腿超过直角，由弯膝把脚送回地面。单段腿按剩余髋高求支撑角。
        float forward = -(float) Math.acos(1 - down * (step ? .58f : .68f));
        part.xRot = Mth.lerp(fold, part.xRot, step ? Math.min(rotation.x, forward) : forward);
        part.yRot = Mth.lerp(fold, part.yRot, rotation.y);
        part.zRot = Mth.lerp(fold, part.zRot, rotation.z);
    }

    private void rub(BedrockPart face, BedrockPart arm) {
        // 单段臂没有肘关节。屈肘时改为朝向随头转动的额头，用原片的肘部摆动保留揉动方向。
        float reach = Mth.clamp((-rightElbow.x - 25 * DEG) / (50 * DEG), 0, 1);
        if (reach == 0) return;
        offset.set(Mth.clamp(rightElbow.y * 5, -1.5f, 1.5f), -6.8f, -5.5f)
                .rotate(torso.rotationZYX(face.zRot, face.yRot, face.xRot))
                .add(face.x - arm.x, face.y - arm.y, face.z - arm.z);
        float distance = offset.length();
        if (distance < .01f) return;
        arm.xRot = Mth.lerp(reach, arm.xRot, -(float) Math.acos(Mth.clamp(offset.y / distance, -1, 1)));
        arm.yRot = Mth.lerp(reach, arm.yRot, (float) Math.atan2(-offset.x, -offset.z));
        arm.zRot *= 1 - reach;
    }

    private void limb(BedrockPart body, BedrockPart part, Vector3f angle, Vector3f elbow) {
        if (part == null) return;
        saved[size++].take(part);
        // 同级枢轴跟随腰部旋转。已经挂在身体下面的部件由原来的父子矩阵带动。
        if (body != null && part.parent == body.parent) {
            offset.set(part.x - body.x, part.y - body.y, part.z - body.z).rotate(torso);
            part.x = body.x + offset.x;
            part.y = body.y + offset.y;
            part.z = body.z + offset.z;
            angle.add(upper);
        }
        if (elbow != null) {
            angle.x += elbow.x * .68f;
            angle.y += elbow.y * .35f;
            angle.z += elbow.z * .18f;
        }
        part.xRot = angle.x;
        part.yRot = angle.y;
        part.zRot = angle.z;
    }

    /** 原生长尾并没有转身关键帧。只消去受压链在父坐标系中的整身转角，再由实际压痕校正位移。 */
    static void orient(BedrockModel<?> model, String root) {
        var pose = DRAWING.get(model);
        if (pose == null || pose.turn.y == 0) return;
        var part = model.getModelMap().get(root);
        if (part == null) return;
        pose.saved[pose.size++].take(part);
        counterTurn(part, pose.turn.y, pose.basis, pose.torso, pose.offset);
    }

    static void counterTurn(BedrockPart part, float yaw, Quaternionf basis, Quaternionf local, Vector3f angles) {
        basis.identity();
        for (var p = part.parent; p != null; p = p.parent) {
            basis.premul(local.rotationZYX(p.zRot, p.yRot, p.xRot).mul(p.additionalQuaternion));
        }
        // 反向旋转的轴为模型的竖轴，先转入尾根的父空间。保留该骨自己的附加旋转。
        basis.transformInverse(angles.set(0, 1, 0));
        local.rotationAxis(-yaw, angles).rotateZYX(part.zRot, part.yRot, part.xRot);
        BoneAngles.near(local, angles.set(part.xRot, part.yRot, part.zRot), angles);
        part.xRot = angles.x;
        part.yRot = angles.y;
        part.zRot = angles.z;
    }

    static void pin(EntityMaid maid, BedrockModel<?> model) {
        if (!TailStepClient.active()) return;
        var pose = DRAWING.get(model);
        if (pose == null) return;
        BoneHitPicker.pin(maid, model, (name, delta) -> {
            var part = model.getModelMap().get(name);
            if (part == null) return false;
            if (pose.size == 0 || pose.saved[pose.size - 1].part != part) pose.saved[pose.size++].take(part);
            part.x += delta.x;
            part.y += delta.y;
            part.z += delta.z;
            return true;
        });
    }

    private void release() {
        while (size > 0) saved[--size].restore();
        POOL.addLast(this);
    }

    static void restore(Object model) {
        var pose = DRAWING.remove(model);
        if (pose != null) pose.release();
    }

    static void endFrame() {
        if (DRAWING.isEmpty()) return;
        DRAWING.values().forEach(BedrockInteractionPose::release);
        DRAWING.clear();
    }
}
