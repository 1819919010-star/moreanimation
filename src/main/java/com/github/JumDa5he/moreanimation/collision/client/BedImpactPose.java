package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.sleepblanket.BlanketBed;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 只在真实睡眠时对当前上身姿势施加床面内偏转和有界回弹。所有工作区属于这一次模型绑定。
 */
final class BedImpactPose {
    private static final class Anchor {
        final CollisionModelOverlay.Joint joint;
        final ContactBones.Node node;
        final Matrix4f parent = new Matrix4f();
        final Vector3f base = new Vector3f();
        boolean present, followsBody;

        Anchor(ContactBones bones, CollisionModelOverlay.Joint joint) {
            this.joint = joint;
            this.node = joint == null ? null : bones.nodes.get(joint.name);
        }
    }

    private final Anchor torso, head, left, right;
    private final ContactBones bones;

    private static final class TailParent {
        final ContactBones.Node node;
        final TailParent parent;
        final Matrix4f world = new Matrix4f();
        long pass, parentVersion, version;
        boolean valid;

        TailParent(ContactBones.Node node, TailParent parent) {
            this.node = node;
            this.parent = parent;
        }
    }

    private Map<String, TailParent> tailPaths;
    private long pass, version;
    private float cosYaw, sinYaw;
    private final Anchor[] upper;
    private final Matrix4f root = new Matrix4f(), world = new Matrix4f(), inverse = new Matrix4f();
    private final Vector3f side = new Vector3f(), along = new Vector3f(), bedCenter = new Vector3f();
    private final Vector3f pivot = new Vector3f(), desired = new Vector3f(), point = new Vector3f();
    private final Vector3f axis = new Vector3f(), delta = new Vector3f(), pixels = new Vector3f();
    private final Vector3f offset = new Vector3f();
    private BlockPos sampledPos, headBlock;
    private Direction facing;
    private long sampledTick = Long.MIN_VALUE;
    private double surface;
    private float sideInput, endInput, headEndInput, headSideInput, yaw, height, leftRise, rightRise;

    BedImpactPose(ContactBones bones, CollisionModelOverlay.Joint body, CollisionModelOverlay.Joint face,
                  CollisionModelOverlay.Joint leftArm, CollisionModelOverlay.Joint rightArm) {
        this.bones = bones;
        torso = new Anchor(bones, body);
        head = new Anchor(bones, face);
        left = new Anchor(bones, leftArm);
        right = new Anchor(bones, rightArm);
        upper = new Anchor[]{torso, head, left, right};
        for (var a : upper) {
            for (var p = a.node == null ? null : a.node.parent; p != null; p = p.parent) {
                if (p == torso.node) {
                    a.followsBody = true;
                    break;
                }
            }
        }
    }

    private boolean bed(EntityMaid maid) {
        var pos = maid.getSleepingPos().orElse(null);
        if (pos == null) return false;
        long tick = maid.level().getGameTime();
        if (tick == sampledTick && pos.equals(sampledPos)) return facing != null;
        sampledPos = pos;
        sampledTick = tick;
        facing = null;
        var level = maid.level();
        if (!level.hasChunkAt(pos)) return false;
        var state = level.getBlockState(pos);
        var bed = BlanketBed.resolve(level, pos);
        if (bed != null) {
            facing = bed.facing();
            headBlock = bed.head();
        } else if (state.getBlock() instanceof BedBlock) {
            Direction direction = state.getValue(BedBlock.FACING);
            headBlock = state.getValue(BedBlock.PART) == BedPart.HEAD ? pos : pos.relative(direction);
            var foot = headBlock.relative(direction.getOpposite());
            if (!level.hasChunkAt(headBlock) || !level.hasChunkAt(foot)) return false;
            var hs = level.getBlockState(headBlock);
            var fs = level.getBlockState(foot);
            if (!hs.is(state.getBlock()) || !fs.is(state.getBlock()) || hs.getValue(BedBlock.PART) != BedPart.HEAD
                    || fs.getValue(BedBlock.PART) != BedPart.FOOT || hs.getValue(BedBlock.FACING) != direction
                    || fs.getValue(BedBlock.FACING) != direction) return false;
            facing = direction;
        } else return false;
        var shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            facing = null;
            return false;
        }
        surface = pos.getY() + shape.max(Direction.Axis.Y);
        along.set(facing.getStepX(), 0, facing.getStepZ());
        side.set(-along.z, 0, along.x);
        return true;
    }

    /**
     * 只沿已绑定的四条短父链采样，保留负缩放、原生附加旋转和当前睡姿。
     */
    private boolean parents(ContactBones.Node n, Matrix4f out, int depth) {
        if (n == null) {
            out.set(root);
            return true;
        }
        if (depth >= 64 || !n.pose.childrenVisible() || !parents(n.parent, out, depth + 1)) return false;
        n.pose.append(out);
        return true;
    }

    private boolean read(Anchor a, Vector3f out) {
        if (a.node == null || !parents(a.node.parent, a.parent, 0)) return false;
        world.set(a.parent);
        a.node.pose.append(world);
        float det = world.determinant3x3();
        if (!world.isFinite() || Math.abs(det) < 1.e-8f) return false;
        world.transformPosition(a.node.pivot, out);
        return out.isFinite();
    }

    boolean apply(EntityMaid maid, CollisionForceState.Pose pose, PoseContactRig contacts, float partial) {
        if (!bed(maid) || !contacts.copyBedRoot(root)) return false;
        var origin = maid.getPosition(partial);
        bedCenter.set((float) (headBlock.getX() + .5 - .5 * along.x - origin.x), (float) (surface - origin.y),
                (float) (headBlock.getZ() + .5 - .5 * along.z - origin.z));
        return applyBasePose(pose, maid.yBodyRot, freeArm(maid, true), freeArm(maid, false));
    }

    private boolean applyBasePose(CollisionForceState.Pose pose, float bodyYaw, boolean leftFree, boolean rightFree) {
        pass++;
        for (var a : upper) a.present = read(a, a.base);
        if (!head.present || !(torso.present || left.present && right.present)) return false;
        if (torso.present) pivot.set(torso.base);
        else pivot.set(left.base).add(right.base).mul(.5f);

        float theta = bodyYaw * Mth.DEG_TO_RAD;
        float c = cosYaw = Mth.cos(theta), s = sinYaw = Mth.sin(theta);
        project(pose.right(), pose.forward(), c, s, delta);
        sideInput = delta.dot(side);
        endInput = delta.dot(along);
        project(pose.headRight(), pose.headForward(), c, s, delta);
        headSideInput = delta.dot(side);
        headEndInput = delta.dot(along);
        project(pose.offsetRight(), pose.offsetForward(), c, s, offset);
        float sideShift = offset.dot(side);
        float endShift = offset.dot(along);
        // 受力从床头朝床尾时肩颈受压更强；从床尾传来的冲量以较小位移传至上身。
        offset.set(side).mul(sideShift).fma(endShift < 0 ? endShift : endShift * .60f, along);
        float headAlong = delta.set(head.base).sub(pivot).dot(along);
        if (Math.abs(headAlong) < .04f && left.present && right.present)
            headAlong = delta.set(left.base).add(right.base).mul(.5f).sub(pivot).dot(along);
        // 蜷身时头部纵向力臂缩短，自然让平移和两肩高差承担更多反馈。
        float facingWeight = Mth.clamp(headAlong / .19f, -1, 1);
        yaw = -sideInput * facingWeight;
        height = Math.min(.045f, Math.max(-endInput * .12f, endInput * .045f));
        leftRise = rightRise = 0;
        for (var a : upper) {
            if (!a.present) continue;
            boolean arm = a == left || a == right;
            float extraTurn = a == head ? -headSideInput * facingWeight : 0;
            float rise = height;
            desired.set(a.base).sub(pivot).rotateY(yaw).add(pivot).add(offset);
            if (arm && (a == left ? leftFree : rightFree)) {
                float lateral = delta.set(a.base).sub(head.base).dot(side);
                float near = Mth.clamp(-sideInput * lateral / .16f, -.55f, .55f);
                // 撞击侧肩膀先抬起，另一侧保持支撑；只增加离床高度。
                rise += Math.max(0, near) * .17f;
                extraTurn += near * .28f;
                if (a == left) leftRise = rise;
                else rightRise = rise;
            }
            if (a == head) {
                desired.fma(headEndInput * .065f, along).fma(headSideInput * .075f, side);
                rise += Math.min(.045f, Math.abs(headEndInput) * .07f);
            }
            desired.y = a.base.y + rise;
            keepOnBed(a);
            if (!read(a, point)) continue;
            delta.set(desired).sub(point);
            inverse.set(a.parent).invert().transformDirection(delta);
            a.node.pose.offset(delta, pixels);
            a.joint.frame.shiftInParent(pixels);
            // 局部轴取父矩阵对床法线的转置映射。绕它旋转可精确保留各顶点世界高度，即使父级非均匀缩放。
            axis.set(a.parent.m01(), a.parent.m11(), a.parent.m21()).normalize();
            if (a.parent.determinant3x3() < 0) axis.negate();
            a.joint.frame.turnInParent(axis, (a.followsBody && torso.present ? 0 : yaw) + extraTurn);
        }
        return true;
    }

    private static boolean freeArm(EntityMaid maid, boolean left) {
        boolean main = (maid.getMainArm() == HumanoidArm.LEFT) == left;
        return (main ? maid.getMainHandItem() : maid.getOffhandItem()).isEmpty() && !maid.isUsingItem();
    }

    private TailParent bindTailParent(ContactBones.Node n, int depth) {
        if (n == null || depth >= 64) return null;
        var path = tailPaths.get(n.name);
        if (path == null) {
            var parent = bindTailParent(n.parent, depth + 1);
            if (n.parent != null && parent == null) return null;
            path = new TailParent(n, parent);
            tailPaths.put(n.name, path);
        }
        return path;
    }

    /**
     * 公共祖先在本次绘制只求一次；祖先刚被尾摆写入时，其子链按新的版本重新求值。
     */
    private boolean updateTailParent(TailParent p) {
        boolean shown = p.parent == null || updateTailParent(p.parent) && p.parent.node.pose.childrenVisible();
        long parentVersion = p.parent == null ? 0 : p.parent.version;
        if (p.pass == pass && p.parentVersion == parentVersion) return p.valid;
        p.pass = pass;
        p.parentVersion = parentVersion;
        p.version = ++version;
        p.valid = shown;
        if (shown) {
            p.world.set(p.parent == null ? root : p.parent.world);
            p.node.pose.append(p.world);
        }
        return shown;
    }

    /**
     * 保留同一尾链弹簧、延迟和段权重，将已经算出的摆向投在床面上，避免向床垫内弯。
     */
    boolean turnTail(String name, Vector3f tangent, float x, float z, Quaternionf rotation, Quaternionf scratch) {
        if (tailPaths == null) {
            tailPaths = new HashMap<>();
            for (String tail : bones.tails.bindings().keySet()) bindTailParent(bones.nodes.get(tail), 0);
        }
        var path = tailPaths.get(name);
        if (path == null || path.parent != null && (!updateTailParent(path.parent) || !path.parent.node.pose.childrenVisible()))
            return false;
        var node = path.node;
        var tailParent = path.parent == null ? root : path.parent.world;
        world.set(tailParent);
        node.pose.append(world);
        world.transformDirection(tangent, point);
        float len = point.length();
        if (!(len > 1.e-7f) || !Float.isFinite(len)) return false;
        project(x, z, cosYaw, sinYaw, delta);
        float bend = (point.z * delta.x - point.x * delta.z) / len;
        if (Math.abs(bend) < 1.e-5f || !Float.isFinite(bend)) return false;
        axis.set(tailParent.m01(), tailParent.m11(), tailParent.m21()).normalize();
        if (tailParent.determinant3x3() < 0) axis.negate();
        scratch.rotationAxis(bend, axis).mul(rotation, rotation);
        path.pass = Long.MIN_VALUE;
        return true;
    }

    private static void project(float right, float forward, float c, float s, Vector3f out) {
        out.set(-c * right - s * forward, 0, -s * right + c * forward);
    }

    private void keepOnBed(Anchor a) {
        // 保留原姿势已经伸出床沿的部分；受力不能让这些上身锚点继续离开床面。
        float ox = delta.set(a.base).sub(bedCenter).dot(side), oz = delta.dot(along);
        float x = delta.set(desired).sub(bedCenter).dot(side), z = delta.dot(along);
        desired.fma(Mth.clamp(x, Math.min(-.49f, ox), Math.max(.49f, ox)) - x, side)
                .fma(Mth.clamp(z, Math.min(-.99f, oz), Math.max(.99f, oz)) - z, along);
        desired.y = Math.max(desired.y, Math.min(bedCenter.y, a.base.y));
    }

    String report() {
        return String.format(Locale.ROOT, "床向 %s；床侧/纵向分量 %.1f/%.1f°；肩抬升 左 %.3f / 右 %.3f 格",
                facing, Math.toDegrees(sideInput), Math.toDegrees(endInput), leftRise, rightRise);
    }
}
