package com.github.JumDa5he.moreanimation.collision.client;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;
import java.util.Random;

/** 覆盖共用模型的姿态隔离、骨块隐藏与整支隐藏、局部改写后的矩阵复用。 */
public final class IkSnapshotCheck {
    public static void main(String[] args) {
        var bone = new Bone();
        BoneHitRig.Transform source = out -> out.location(bone, bone.mesh, bone.children);
        var first = new BoneHitPose(null, source);
        var tip = new BoneHitPose(first, source);
        var other = new BoneHitPose(null, source);
        var root = new Matrix4f().rotationY(.8f);
        first.capture();
        tip.capture();
        Matrix4f expected = bone.appendLocal(bone.appendLocal(new Matrix4f(root)));
        bone.x = 7.5f;
        other.capture();
        bone.x = -2;
        require(tip.matrix(root).equals(expected, .000001f));
        require(!other.matrix(root).equals(first.matrix(root), .000001f));
        bone.mesh = false;
        first.capture();
        bone.mesh = true;
        tip.capture();
        require(!first.visible && tip.visible);
        bone.children = false;
        first.capture();
        tip.capture();
        require(first.visible && !tip.visible);
        bone.children = true;
        first.capture();
        tip.capture();
        require(tip.visible && tip.matrix(root).equals(bone.appendLocal(bone.appendLocal(new Matrix4f(root))), .000001f));

        rays();
        var space = new ContactSpace();
        var torso = new Bone();
        var arm = new Bone();
        var palm = new Bone();
        var head = new Bone();
        var body = node(null, torso);
        var joint = node(body, arm);
        var end = node(joint, palm);
        var sibling = node(body, head);
        require(space.update(end) && space.update(sibling));
        arm.x++;
        space.invalidate(joint);
        require(space.update(end) && space.update(sibling));
        require(torso.reads == 1 && head.reads == 1 && arm.reads == 2 && palm.reads == 2);
        Matrix4f after = new Matrix4f(end.world);
        space.invalidate();
        require(space.update(end) && after.equals(end.world, 0));
        require(torso.reads == 2 && arm.reads == 3 && palm.reads == 3);
        System.out.println("通过共享模型隔离、可见性、局部更新及整帧重算对照");
    }

    /** 用完整世界矩阵生成穿过内点或边角的射线，粗筛不能漏掉任意真命中。 */
    private static void rays() {
        var random = new Random(231);
        for (int i = 0; i < 4096; i++) {
            var parent = transform(random).mul(transform(random));
            var local = transform(random);
            float x = random.nextFloat(), y = random.nextFloat(), z = random.nextFloat();
            var bounds = BoneHitBounds.of(x, y, z, local);
            var direction = new Vec3(random.nextDouble() - .5, random.nextDouble() - .5, random.nextDouble() - .5).normalize();
            var point = new Vector3f((i & 1) == 0 ? -1 : 1, (i & 2) == 0 ? -1 : 1, (i & 4) == 0 ? -1 : 1);
            if ((i & 8) == 0) point.mul(random.nextFloat(), random.nextFloat(), random.nextFloat());
            new Matrix4f(parent).translate(x, y, z).mul(local).transformPosition(point);
            var start = new Vec3(point.x, point.y, point.z).subtract(direction.scale(random.nextDouble() * 4));
            require(bounds.nearRay(parent, start.x, start.y, start.z, direction, 4));
        }
        var unit = new Matrix4f();
        require(!BoneHitBounds.of(0, 0, 0, unit).nearRay(unit, 5, 0, 0, new Vec3(0, 1, 0), 4));
    }

    private static Matrix4f transform(Random r) {
        return new Matrix4f().translate(r.nextFloat(), r.nextFloat(), r.nextFloat())
                .rotateZYX(r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6)
                .scale(r.nextFloat() * 4 - 2, r.nextFloat() * 4 - 2, r.nextFloat() * 4 - 2);
    }

    private static ContactBones.Node node(ContactBones.Node parent, Bone bone) {
        var n = new ContactBones.Node("Test", "", bone, new Vector3f(), List.of());
        n.attach(parent);
        return n;
    }

    private static void require(boolean result) {
        if (!result) throw new AssertionError("骨骼矩阵或快照状态异常");
    }

    private static final class Bone implements ILocationBone, ContactBones.Access {
        float x = 3;
        int reads;
        boolean mesh = true, children = true;
        public float getPivotX() { return x; }
        public float getPivotY() { return 5; }
        public float getPivotZ() { return 1; }
        public float getRotationX() { return .123f; }
        public float getRotationY() { return -.31f; }
        public float getRotationZ() { return .8f; }
        public float getScaleX() { return 1.15f; }
        public float getScaleY() { return -.75f; }
        public float getScaleZ() { return 1; }
        public float getPositionX() { return 2.5f; }
        public float getPositionY() { return 1; }
        public float getPositionZ() { return -3; }

        Matrix4f appendLocal(Matrix4f m) {
            float px = getPivotX() / 16, py = getPivotY() / 16, pz = getPivotZ() / 16;
            return m.translate(px - getPositionX() / 16, py + getPositionY() / 16, pz + getPositionZ() / 16)
                    .rotateZYX(getRotationZ(), getRotationY(), getRotationX())
                    .scale(getScaleX(), getScaleY(), getScaleZ()).translate(-px, -py, -pz);
        }

        public void append(Matrix4f m) { reads++; appendLocal(m); }
        public void rotation(Vector3f out) { out.zero(); }
        public void rotate(Vector3f value) {}
        public void position(Vector3f out) { out.zero(); }
        public void move(Vector3f value) {}
        public void offset(Vector3f delta, Vector3f out) { out.set(delta); }
        public boolean childrenVisible() { return children; }
        public boolean visible() { return mesh; }
    }
}
