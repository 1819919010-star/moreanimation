package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.Converter;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.tree.RawGeometryTree;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.render.GeoBuilder;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Random;

/** 覆盖共用模型的姿态隔离、骨块隐藏与整支隐藏、局部改写后的矩阵复用。 */
public final class IkSnapshotCheck {
    /** 同一份静态模型的两个播放实例必须读取各自的骨值，同名但重新构建的模型不得合并。 */
    private static void sharedGeometry() throws Exception {
        byte[] data = """
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.share","texture_width":32,"texture_height":32},
                  "bones":[{"name":"Head","pivot":[0,20,0],"cubes":[{"origin":[-4,20,-4],"size":[8,8,8],"uv":[0,0]}]}]
                }]}
                """.getBytes(StandardCharsets.UTF_8);
        var builder = GeoBuilder.getGeoBuilder();
        var model = builder.constructGeoModel(RawGeometryTree.parseHierarchy(Converter.fromInputStream(new ByteArrayInputStream(data))));
        var first = new AnimatedGeoModel(model);
        var second = new AnimatedGeoModel(model);
        var copy = new AnimatedGeoModel(builder.constructGeoModel(
                RawGeometryTree.parseHierarchy(Converter.fromInputStream(new ByteArrayInputStream(data)))));
        require(BoneHitRig.sameGecko(first, second));
        require(!BoneHitRig.sameGecko(first, copy));
        var bindings = BoneHitRig.gecko(first).bindings();
        require(bindings.length > 0);
        var shared = bindings[0].bone();
        require(shared.name().equals("Head"));
        var a = new BoneHitPose(null, BoneHitRig.geckoBones(first).bind(shared));
        var b = new BoneHitPose(null, BoneHitRig.geckoBones(second).bind(shared));
        first.bones().get("Head").setPositionX(4);
        second.bones().get("Head").setPositionX(-8);
        a.capture();
        b.capture();
        var world = new Matrix4f();
        require(a.visible && b.visible && a.matrix(world).m30() == -.25f && b.matrix(world).m30() == .5f);
        second.bones().get("Head").setCubesHidden(true);
        b.capture();
        a.capture();
        require(a.visible && !b.visible);
    }

    /** 原生尾根可挂在带额外旋转的父骨下。压痕的局部增量用正 X，整身转过半圈时仍保留尾链朝向。 */
    private static void nativeTail() {
        var hip = new BedrockPart();
        var base = new BedrockPart();
        var tail = new BedrockPart();
        hip.xRot = -.46f;
        hip.additionalQuaternion.rotationZ(.27f);
        base.parent = hip;
        base.yRot = .85f;
        base.zRot = -.12f;
        tail.parent = base;
        var parent = new BoneHitPose(null, out -> out.bedrock(hip));
        var middle = new BoneHitPose(parent, out -> out.bedrock(base));
        var tip = new BoneHitPose(middle, out -> out.bedrock(tail));
        parent.capture();
        middle.capture();
        tip.capture();
        Matrix4f root = new Matrix4f().translation(1, 2, 3).rotateY(.7f).scale(.45f);
        Vector3f shift = new Vector3f(-.29f, .17f, .48f);
        var delta = tip.offsetInParent(root, new Vector3f(shift), new Matrix4f()).div(16);
        require(middle.matrix(root).transformDirection(delta).equals(shift, .00001f));

        var basis = new Quaternionf();
        var local = new Quaternionf();
        var angles = new Vector3f();
        var identity = new Matrix4f();
        parent.capture();
        middle.capture();
        for (int k = 0; k <= 36; k++) {
            float yaw = (float) (Math.PI * k / 36);
            tail.xRot = (float) Math.PI;
            tail.yRot = -.93f;
            tail.zRot = .14f;
            tip.capture();
            var before = new Matrix4f(tip.matrix(identity));
            BedrockInteractionPose.counterTurn(tail, yaw, basis, local, angles);
            tip.capture();
            var after = new Matrix4f().rotationY(yaw).mul(tip.matrix(identity));
            if (!after.equals(before, .00002f))
                throw new AssertionError("转身后尾链旋转漂移 " + yaw + " " + angles + "\n" + before + "\n" + after);
        }
    }

    private static void mixedAxes() {
        var random = new Random(0x2453);
        var q = new Quaternionf();
        var r = new Quaternionf();
        var v = new Vector3f();
        for (int n = 0; n < 4096; n++) {
            float x = random.nextFloat(-3.14f, 3.14f);
            float z = random.nextFloat(-3.14f, 3.14f);
            float y = n < 64 ? (float) Math.copySign(Math.PI / 2, n - 32) : random.nextFloat(-3.14f, 3.14f);
            q.rotationZYX(z, y, x);
            BoneAngles.zyx(q, v);
            // 用双精度重建参考矩阵，避免单精度由正弦反推余弦时在直角附近引入额外误差。
            var rebuilt = new Matrix4d().rotationZYX(v.z, v.y, v.x);
            require(new Matrix4f().rotation(q).equals(new Matrix4f(rebuilt), .00001f));
            BoneAngles.near(q, v.set(x, y, z), v);
            require(Math.abs(r.rotationZYX(v.z, v.y, v.x).dot(q)) > .999999f);
            require(v.distance(x, y, z) < .001f);
        }
    }

    /** 回放大酒狐实测偏差，并扫描摆尾跨过原来 0.6 格上限的过程。 */
    private static void pinnedChain() {
        var pin = new TailPin();
        var base = new BedrockPart();
        var mid = new BedrockPart();
        var tip = new BedrockPart();
        base.yRot = .14f;
        mid.xRot = -.26f;
        mid.xScale = 1.2021f;
        mid.yScale = 1.0866f;
        mid.zScale = .34f;
        var a = new BoneHitPose(null, part -> part.bedrock(base));
        var b = new BoneHitPose(a, part -> part.bedrock(mid));
        var c = new BoneHitPose(b, part -> part.bedrock(tip));
        var world = new Matrix4f().translation(.4f, -.8f, .6f).rotateY(.71f).scale(-.8f, .8f, .8f);
        var axis = new Vec3(.11, .55, -.28).normalize();
        var point = new Vector3f(.03f, .17f, .14f);
        var limit = new Vector3f();
        for (int i = 1; i <= 900; i++) {
            base.x = base.y = base.z = mid.x = mid.y = mid.z = tip.x = tip.y = tip.z = 0;
            a.capture();
            b.capture();
            c.capture();
            var before = c.matrix(world).transformPosition(new Vector3f(point));
            var shift = axis.scale(i * .001);
            int count = pin.plan(c, world, shift, .12, 3, false);
            require(count == (i <= 120 ? 1 : 3));
            for (int j = 0; j < count; j++) {
                var part = j == 0 ? tip : j == 1 ? mid : base;
                var delta = pin.offset(j);
                part.x += delta.x;
                part.y += delta.y;
                part.z += delta.z;
            }
            a.capture();
            b.capture();
            c.capture();
            var after = c.matrix(world).transformPosition(new Vector3f(point));
            require(after.sub(before).equals(shift.toVector3f(), .00001f));
            require(limit.distance(pin.offset(0)) < .20f);
            limit.set(pin.offset(0));
        }
        // 单骨尾只校正一次。转身保持尾根处理，超界、无穷及不可逆父矩阵不能写入。
        require(pin.plan(a, world, axis.scale(.622141), .1, 1, false) == 1);
        require(pin.plan(c, world, axis.scale(.622141), .1, 2, false) == 2);
        require(pin.plan(a, world, new Vec3(1.5, 0, 0), .1, 3, true) == 1);
        require(pin.plan(a, world, new Vec3(1.50001, 0, 0), .1, 1, true) == 0);
        require(pin.plan(a, world, new Vec3(Double.NaN, 0, 0), .1, 1, false) == 0);
        require(pin.plan(a, world.zero(), axis, .1, 1, false) == 0);
    }

    public static void main(String[] args) throws Exception {
        mixedAxes();
        sharedGeometry();
        nativeTail();
        pinnedChain();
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
        // 压扁并镜像的父骨会放大局部偏移，必须用父矩阵逆变换并忽略平移量。
        var parent = first.matrix(root);
        var sampled = new Vector3f(.075f, -.012f, 1.175f);
        var difference = parent.transformDirection(new Vector3f(sampled));
        var offset = tip.offsetInParent(root, new Vector3f(difference), new Matrix4f());
        require(offset.length() > 16 && offset.length() < 32);
        var restored = parent.transformDirection(offset.mul(-1f / 16, 1f / 16, 1f / 16));
        require(restored.equals(difference, .000001f));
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
        System.out.println("通过共享模型隔离、可见性、900 组压尾位移、局部更新及整帧重算对照");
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
