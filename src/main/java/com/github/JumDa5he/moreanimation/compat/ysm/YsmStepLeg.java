package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
import com.github.JumDa5he.moreanimation.client.FootGoal;
import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.JumDa5he.moreanimation.client.TailStepClient;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** 只在 YSM 玩家第三人称模型提交前写入一侧腿，随后按相反顺序还原。 */
public final class YsmStepLeg {
    private static final Map<Object, YsmPoseBuffer> OPEN = new IdentityHashMap<>();
    private static boolean warned;
    private final YsmPoseBuffer undo = new YsmPoseBuffer();
    private final PoseStack local = new PoseStack();
    private final List<ILocationBone> parents = new ArrayList<>();
    private final Joint thigh, shin, foot;
    private final YsmAccess access;

    private record Joint(Object raw, ILocationBone bone, Vector3f pivot) {}

    private YsmStepLeg(YsmSkeleton skeleton, Object runtime, boolean left) throws ReflectiveOperationException {
        access = YsmAccess.pose();
        String side = left ? "left" : "right";
        thigh = joint(skeleton, side + "leg", side + "upperleg", side + "thigh");
        shin = joint(skeleton, side + "lowerleg", side + "shin", side + "calf");
        foot = joint(skeleton, side + "foot", side + "ankle");
        if (thigh == null || shin == null || foot == null) return;
        var shapes = skeleton.geometry(runtime);
        var shape = shapes.get(access.boneName(thigh.raw));
        if (shape != null) {
            while (!shape.parent().isEmpty() && parents.size() < 48) {
                Object raw = skeleton.named.get(shape.parent());
                if (raw == null) break;
                parents.add((ILocationBone) access.locate.invoke(raw));
                shape = shapes.get(shape.parent());
                if (shape == null) break;
            }
            Collections.reverse(parents);
        } else {
            // 没有本地网格的标准骨架仍能按实际存在的躯干骨求解，别名不能重复乘入。
            for (String key : List.of("guiroot", "mroot", "root", "mallbody", "allbody", "downbody", "leg", "legs")) {
                var raw = skeleton.tracks.normalized(key);
                if (raw == null || key.equals("mroot") && raw == skeleton.tracks.normalized("mallbody")) continue;
                var bone = (ILocationBone) access.locate.invoke(raw);
                if (!parents.contains(bone)) parents.add(bone);
            }
        }
    }

    private Joint joint(YsmSkeleton skeleton, String... names) throws ReflectiveOperationException {
        for (var key : names) {
            Object raw = skeleton.tracks.normalized(key);
            if (!access.locate.getDeclaringClass().isInstance(raw)) continue;
            var bone = (ILocationBone) access.locate.invoke(raw);
            return new Joint(raw, bone, new Vector3f(bone.getPivotX(), bone.getPivotY(), bone.getPivotZ()).div(16));
        }
        return null;
    }

    public static void apply(Object animatable, PoseStack root, float partial) {
        if (!TailStepClient.active() || !StandingHandRenderSpace.worldPass()) return;
        try {
            var a = YsmAccess.pose();
            if (!(a.owner(animatable) instanceof AbstractClientPlayer player)) return;
            var mc = Minecraft.getInstance();
            if (player == mc.player && mc.options.getCameraType().isFirstPerson()) return;
            var goal = TailStepClient.goal(player, partial);
            if (goal == null) return;
            Object runtime = a.runtime(animatable);
            if (runtime == null || player.isSpectator() || player.isInvisible()) return;
            var skeleton = YsmSkeleton.get(runtime, null);
            int slot = goal.left() ? 0 : 1;
            var leg = skeleton.legs[slot];
            if (leg == null) skeleton.legs[slot] = leg = new YsmStepLeg(skeleton, runtime, goal.left());
            if (leg.thigh == null || leg.shin == null || leg.foot == null || leg.undo.size() != 0) return;
            OPEN.put(animatable, leg.undo);
            leg.pose(root, player, partial, goal);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError err) {
            restore(animatable);
            failure(err);
        }
    }

    private void pose(PoseStack root, AbstractClientPlayer player, float partial, FootGoal goal)
            throws ReflectiveOperationException {
        Vec3 origin = player.getPosition(partial);
        var m = local.last().pose();
        if (!StandingHandRenderSpace.modelRelativeToWorld(root.last().pose(), origin, m)) return;
        local.last().normal().identity();
        for (var p : parents) RenderUtils.prepMatrixForBone(local, p);
        if (!m.isFinite() || Math.abs(m.determinant3x3()) < 1.e-7f) return;
        float scale = m.transformDirection(new Vector3f(0, 1, 0)).length();
        double a = thigh.pivot.distance(shin.pivot) * scale;
        double b = shin.pivot.distance(foot.pivot) * scale;
        if (a < .035 || b < .035 || a + b > 3) return;
        float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        var forward = Vec3.directionFromRotation(0, yaw);
        Vector3f base = m.transformPosition(new Vector3f(thigh.pivot).add(offset(thigh)));
        Vec3 hip = origin.add(base.x, base.y, base.z);
        double heel = Mth.clamp(foot.pivot.y * scale, .04, .18);
        Vec3 ankle = goal.sole(hip.add(0, -a - b - heel, 0)).add(0, heel, 0);
        Vec3 knee = goal.knee(hip, ankle, forward, a, b);
        turn(thigh, shin, knee.subtract(origin), m);
        turn(shin, foot, ankle.subtract(origin), m);
        // 抵消膝盖带来的俯仰，保留模型自身的脚部绑定角度和玩家当前朝向。
        var relative = new Quaternionf().setFromUnnormalized(m).invert()
                .mul(new Quaternionf().rotationY((float) Math.toRadians(180 - yaw)));
        var bind = access.bindRotation(foot.raw);
        rotate(foot, relative.rotateZYX(bind.z, bind.y, bind.x));
        write(foot, 7, (float) (scale / m.transformDirection(new Vector3f(0, 1, 0)).length()));
    }

    private Vector3f offset(Joint j) {
        return new Vector3f(-j.bone.getPositionX(), j.bone.getPositionY(), j.bone.getPositionZ()).div(16);
    }

    /** 在各自父空间计算方向。超出静态腿长时只沿骨轴延展，并以子关节局部偏移消除误差。 */
    private void turn(Joint parent, Joint child, Vec3 target, Matrix4f m) throws ReflectiveOperationException {
        var to = new Matrix4f(m).invert().transformPosition(target.toVector3f()).sub(parent.pivot).sub(offset(parent));
        var axis = new Vector3f(child.pivot).sub(parent.pivot);
        float y = (float) Math.sqrt(Math.max(.0001, to.lengthSquared() - axis.x * axis.x - axis.z * axis.z));
        float stretch = Math.abs(axis.y) < .01f ? 1 : Mth.clamp(y / Math.abs(axis.y), .6f, 2.7f);
        write(parent, 7, stretch);
        axis.mul(parent.bone.getScaleX(), stretch, parent.bone.getScaleZ());
        if (to.lengthSquared() < 1.e-8 || axis.lengthSquared() < 1.e-8) throw new ArithmeticException("腿部骨轴退化");
        rotate(parent, new Quaternionf().rotationTo(axis.normalize(), to.normalize()));
        RenderUtils.prepMatrixForBone(local, parent.bone);
        var offset = new Matrix4f(m).invert().transformPosition(target.toVector3f()).sub(child.pivot).mul(16);
        write(child, 3, -offset.x);
        write(child, 4, offset.y);
        write(child, 5, offset.z);
    }

    private void rotate(Joint joint, Quaternionf rotation) throws ReflectiveOperationException {
        var angles = BoneAngles.zyx(rotation, new Vector3f());
        for (int i = 0; i < 3; i++) write(joint, i, angles.get(i));
    }

    private void write(Joint joint, int component, float value) throws ReflectiveOperationException {
        if (!Float.isFinite(value)) throw new ArithmeticException("无效的腿部变换");
        float old = access.read(joint.raw, component);
        if (value == old) return;
        undo.add(joint.raw, component, old);
        access.write(joint.raw, component, value);
    }

    static void restore(Object animatable) {
        var undo = OPEN.remove(animatable);
        if (undo != null) {
            try {
                undo.restore(YsmAccess.pose().channels, YsmStepLeg::failure);
            } catch (ReflectiveOperationException err) {
                failure(err);
            }
        }
    }

    private static void failure(Throwable err) {
        if (!warned) org.apache.logging.log4j.LogManager.getLogger().warn("本次踩尾腿部求解已撤回", err);
        warned = true;
    }
}
