package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.JumDa5he.moreanimation.client.render.BoneGeometry;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * 两后端使用同一份实际髋膝踝层级与足底坐标，仅在模型初次绑定时查树和读网格。
 */
public final class CollisionLegRig {
    @FunctionalInterface
    private interface Setter {
        void set(int channel, float value);
    }

    private record Bone(String name, String parent, ILocationBone pose, Setter setter) {
    }

    static final int LEFT = 0, RIGHT = 1;
    private final Bone pelvis;
    private final Bone[] trunk;
    private final Leg[] legs;
    private final Matrix4f model = new Matrix4f(), branch = new Matrix4f(), shoeWorld = new Matrix4f();
    private final Vector3f savedPelvis = new Vector3f(), work = new Vector3f();
    private final Quaternionf blended = new Quaternionf(), base = new Quaternionf();
    private boolean painted;
    private int paintSides;
    private boolean paintPelvis;
    private final Vector3f finalPelvis = new Vector3f();

    private static final class Leg {
        final Bone[] chain;
        final Bone upper, lower, foot;
        final Vector3f sole;
        final FootGeometry geometry;
        final Bone[] shoeBranch;
        final Vector3f[] expected = {new Vector3f(), new Vector3f(), new Vector3f()};
        final Vector3f[] saved = {new Vector3f(), new Vector3f(), new Vector3f()};

        Leg(Bone[] chain, Bone upper, Bone lower, Bone foot, FootGeometry.Anchor shoe, Bone[] shoeBranch) {
            this.chain = chain;
            this.upper = upper;
            this.lower = lower;
            this.foot = foot;
            this.sole = shoe.sole();
            this.geometry = shoe.shoe();
            this.shoeBranch = shoeBranch;
        }

        int writes() {
            return foot == null ? 2 : 3;
        }

        Bone bone(int i) {
            return i == 0 ? upper : i == 1 ? lower : foot;
        }
    }

    private CollisionLegRig(Bone pelvis, Bone[] trunk, Leg[] legs) {
        this.pelvis = pelvis;
        this.trunk = trunk;
        this.legs = legs;
    }

    public static CollisionLegRig gecko(AnimatedGeoModel model) {
        var actual = model.bones();
        if (!actual.containsKey("AllBody")) return null;
        Map<String, Bone> bones = new HashMap<>();
        for (var b : actual.values()) {
            String parent = b.geoBone().parent() == null ? "" : b.geoBone().parent().name();
            bones.put(b.getName(), new Bone(b.getName(), parent, b, (axis, value) -> {
                switch (axis) {
                    case 0 -> b.setRotationX(value);
                    case 1 -> b.setRotationY(value);
                    case 2 -> b.setRotationZ(value);
                    case 3 -> b.setPositionX(value);
                    case 4 -> b.setPositionY(value);
                    case 5 -> b.setPositionZ(value);
                    default -> throw new IllegalArgumentException();
                }
            }));
        }
        return build(bones, name -> {
            var bone = actual.get(name);
            return bone == null ? null : FootGeometry.gecko(name, bone);
        });
    }

    public static CollisionLegRig ysm(EntityMaid maid, Object runtime, Map<String, Object> named) {
        if (!named.containsKey("AllBody")) return null;
        try {
            Object revision = named.get("AllBody");
            YsmHandles access = YsmHandles.get();
            Map<String, ILocationBone> poses = new HashMap<>();
            for (var e : named.entrySet()) poses.put(e.getKey(), access.pose(e.getValue()));
            var shapes = YsmHitHierarchy.find(maid.getYsmModelId(), runtime, poses, revision);
            Map<String, Bone> bones = new HashMap<>();
            for (var entry : shapes.entrySet()) {
                String name = entry.getKey();
                Object raw = named.get(name);
                ILocationBone pose = poses.get(name);
                if (raw != null && pose != null)
                    bones.put(name, new Bone(name, entry.getValue().parent(), pose, (k, v) -> access.set(raw, k, v)));
            }
            return build(bones, name -> {
                var bone = shapes.get(name);
                return bone == null ? null : bone.shoe();
            });
        } catch (Exception | LinkageError ex) {
            return null;
        }
    }

    /**
     * YSM 的位置视图由 native 对象缓存；只保存已验证的方法句柄和本模型骨引用。
     */
    private static final class YsmHandles {
        private static YsmHandles cached;
        final MethodHandle locate;
        final MethodHandle[] set = new MethodHandle[6];

        private YsmHandles() throws ReflectiveOperationException {
            var lookup = MethodHandles.publicLookup();
            var access = com.github.JumDa5he.moreanimation.compat.ysm.YsmAccess.require();
            var location = access.locate;
            locate = lookup.unreflect(location).asType(MethodType.methodType(Object.class, Object.class));
            for (int i = 0; i < set.length; i++)
                set[i] = lookup.unreflect(access.writer(i)).asType(MethodType.methodType(void.class, Object.class, float.class));
        }

        static YsmHandles get() throws ReflectiveOperationException {
            if (cached == null) cached = new YsmHandles();
            return cached;
        }

        ILocationBone pose(Object b) {
            try {
                return (ILocationBone) (Object) locate.invokeExact(b);
            } catch (Throwable ex) {
                throw new IllegalStateException(ex);
            }
        }

        void set(Object b, int i, float v) {
            try {
                set[i].invokeExact(b, v);
            } catch (Throwable ex) {
                throw new IllegalStateException(ex);
            }
        }
    }

    private static CollisionLegRig build(Map<String, Bone> bones, Function<String, FootGeometry> geometry) {
        Bone pelvis = bones.get("AllBody");
        if (pelvis == null) return null;
        Bone[] trunk = path(bones, pelvis, null);
        if (trunk == null) return null;
        Leg[] legs = new Leg[2];
        for (int s = 0; s < 2; s++) {
            String side = s == LEFT ? "Left" : "Right";
            Bone h = bones.getOrDefault(side + "Leg", bones.get(side + "Thigh")), k = bones.getOrDefault(side + "LowerLeg", bones.get(side + "Shin")), a = bones.get(side + "Foot");
            if (h == null || k == null || !k.parent.equals(h.name)) continue;
            if (a != null && !a.parent.equals(k.name)) a = null;
            Bone[] chain = path(bones, h, pelvis);
            if (chain == null) continue;
            var shoe = FootGeometry.resolve(side, k.name, a == null ? null : a.name, a == null ? 0 : a.pose.getPivotX(),
                    a == null ? 0 : a.pose.getPivotY(), a == null ? 0 : a.pose.getPivotZ(), geometry,
                    name -> {
                        var bone = bones.get(name);
                        return bone == null ? null : bone.parent;
                    });
            if (shoe == null) continue;
            var carrier = bones.get(shoe.carrier());
            if (carrier == null) continue;
            Bone[] line = new Bone[0];
            if (carrier == k) a = null;
            else if (carrier != a) {
                if (a == null) continue;
                var parents = path(bones, carrier, a);
                if (parents == null) continue;
                line = java.util.Arrays.copyOf(parents, parents.length + 1);
                line[parents.length] = carrier;
            }
            legs[s] = new Leg(chain, h, k, a, shoe, line);
        }
        return legs[0] == null && legs[1] == null ? null : new CollisionLegRig(pelvis, trunk, legs);
    }

    int availableSides() {
        return (legs[0] == null ? 0 : 1) | (legs[1] == null ? 0 : 2);
    }

    private static Bone[] path(Map<String, Bone> bones, Bone child, Bone stop) {
        var result = new ArrayList<Bone>();
        Bone b = bones.get(child.parent);
        while (b != stop) {
            if (b == null || result.size() > 32 || result.contains(b)) return null;
            result.add(b);
            b = bones.get(b.parent);
        }
        Collections.reverse(result);
        return result.toArray(Bone[]::new);
    }

    /**
     * 坐标均相对该实体的插值位置，避免远坐标的浮点抖动。
     */
    static final class Frame {
        boolean physicalAnkle = true;
        float shoeBottom;
        final Matrix4f parent = new Matrix4f(), upper = new Matrix4f(), lower = new Matrix4f(), foot = new Matrix4f();
        final Vector3f hip = new Vector3f(), knee = new Vector3f(), ankle = new Vector3f(), sole = new Vector3f();
        final Quaternionf[] rotation = {new Quaternionf(), new Quaternionf(), new Quaternionf()};
    }

    /**
     * 侧卧时最低点可能是鞋侧或鞋尖。把鞋盒的三个半轴投影到世界竖轴，沿用已经算好的鞋底中心。
     */
    static float shoeBottom(FootGeometry shoe, Matrix4fc world, float soleY) {
        float width = Math.abs(world.m01()) * (shoe.x1() - shoe.x0());
        float depth = Math.abs(world.m21()) * (shoe.z1() - shoe.z0());
        float height = Math.min(0, world.m11()) * (shoe.y1() - shoe.y0());
        return soleY + height / 16 - (width + depth) / 32;
    }

    static final class Sample {
        final Frame[] legs = {new Frame(), new Frame()};
        final Matrix4f pelvisParent = new Matrix4f();
        Vec3 origin = Vec3.ZERO;
        long tick = Long.MIN_VALUE;
    }

    boolean capture(EntityMaid maid, PoseStack stack, float partial, Sample out) {
        return readCurrentPose(maid, stack, partial, out);
    }

    boolean readCurrentPose(EntityMaid maid, PoseStack stack, float partial, Sample out) {
        out.origin = maid.getPosition(partial);
        return StandingHandRenderSpace.modelRelativeToWorld(stack.last().pose(), out.origin, model) && readPose(model, out);
    }

    boolean readPose(Matrix4fc root, Sample out) {
        var pelvisParent = out.pelvisParent.set(root);
        for (var b : trunk) BoneGeometry.append(pelvisParent, b.pose);
        branch.set(pelvisParent);
        BoneGeometry.append(branch, pelvis.pose);
        for (int s = 0; s < 2; s++) {
            var leg = legs[s];
            if (leg == null) continue;
            var frame = out.legs[s];
            frame.parent.set(branch);
            for (var b : leg.chain) BoneGeometry.append(frame.parent, b.pose);
            frame.upper.set(frame.parent);
            BoneGeometry.append(frame.upper, leg.upper.pose);
            frame.lower.set(frame.upper);
            BoneGeometry.append(frame.lower, leg.lower.pose);
            frame.foot.set(frame.lower);
            frame.physicalAnkle = leg.foot != null;
            if (frame.physicalAnkle) BoneGeometry.append(frame.foot, leg.foot.pose);
            pivot(frame.upper, leg.upper.pose, frame.hip);
            pivot(frame.lower, leg.lower.pose, frame.knee);
            shoeWorld.set(frame.foot);
            for (var child : leg.shoeBranch) BoneGeometry.append(shoeWorld, child.pose);
            shoeWorld.transformPosition(leg.sole, frame.sole);
            frame.shoeBottom = shoeBottom(leg.geometry, shoeWorld, frame.sole.y);
            // 鞋挂在小腿时没有可单独转鞋的踝轴，由实际小腿直接驱动鞋底点。
            if (frame.physicalAnkle) pivot(frame.foot, leg.foot.pose, frame.ankle);
            else frame.ankle.set(frame.sole);
            for (int i = 0; i < leg.writes(); i++) rotation(leg.bone(i).pose, frame.rotation[i]);
            if (!frame.foot.isFinite() || frame.foot.determinant3x3() < 1e-7f) return false;
        }
        return true;
    }

    /**
     * 从当前基姿的髋、膝、踝矩阵直接还原锁定点，复用绑定时记录的鞋面子链。
     */
    boolean materialPoint(Sample sample, int side, String name, Vec3 local, Vector3f out) {
        var leg = legs[side];
        var f = sample.legs[side];
        Bone hit;
        Matrix4f transform;
        if (leg.upper.name.equals(name)) {
            hit = leg.upper;
            transform = f.upper;
        } else if (leg.lower.name.equals(name)) {
            hit = leg.lower;
            transform = f.lower;
        } else if (leg.foot != null && leg.foot.name.equals(name)) {
            hit = leg.foot;
            transform = f.foot;
        } else {
            hit = null;
            transform = shoeWorld.set(f.foot);
            for (var child : leg.shoeBranch) {
                BoneGeometry.append(transform, child.pose);
                if (child.name.equals(name)) {
                    hit = child;
                    break;
                }
            }
            if (hit == null) return false;
        }
        out.set((float) local.x + hit.pose.getPivotX() / 16, (float) local.y + hit.pose.getPivotY() / 16,
                (float) local.z + hit.pose.getPivotZ() / 16);
        transform.transformPosition(out);
        return out.isFinite();
    }

    private static void pivot(Matrix4f matrix, ILocationBone b, Vector3f v) {
        matrix.transformPosition(v.set(b.getPivotX() / 16, b.getPivotY() / 16, b.getPivotZ() / 16));
    }

    private static Quaternionf rotation(ILocationBone p, Quaternionf v) {
        return v.rotationZYX(p.getRotationZ(), p.getRotationY(), p.getRotationX());
    }

    static final class Output {
        final Quaternionf[] delta = new Quaternionf[6];
        final Vector3f pelvisShift = new Vector3f();

        Output() {
            for (int i = 0; i < delta.length; i++) delta[i] = new Quaternionf();
        }

        void set(Output o) {
            for (int i = 0; i < 6; i++) delta[i].set(o.delta[i]);
            pelvisShift.set(o.pelvisShift);
        }

        void zero() {
            for (var d : delta) d.identity();
            pelvisShift.zero();
        }
    }

    void paint(Output a, Output b, float t) {
        paint(a, b, t, 3, true);
    }

    void paint(Output a, Output b, float t, int sides, boolean shiftPelvis) {
        if (painted) throw new IllegalStateException("腿部写入未还原");
        sides &= availableSides();
        paintSides = sides;
        paintPelvis = shiftPelvis;
        if (shiftPelvis)
            savedPelvis.set(pelvis.pose.getPositionX(), pelvis.pose.getPositionY(), pelvis.pose.getPositionZ());
        for (int s = 0; s < 2; s++)
            if ((sides & (1 << s)) != 0) for (int i = 0; i < legs[s].writes(); i++) {
                var p = legs[s].bone(i).pose;
                legs[s].saved[i].set(p.getRotationX(), p.getRotationY(), p.getRotationZ());
            }
        painted = true;
        if (shiftPelvis) {
            work.set(a.pelvisShift).lerp(b.pelvisShift, t).add(savedPelvis);
            write3(pelvis, 3, work);
        }
        for (int s = 0; s < 2; s++)
            if ((sides & (1 << s)) != 0) for (int i = 0; i < legs[s].writes(); i++) {
                int k = s * 3 + i;
                Bone joint = legs[s].bone(i);
                blended.set(a.delta[k]).slerp(b.delta[k], t).mul(rotation(joint.pose, base)).normalize();
                // 与渲染端的 ZYX 次序严格互逆；同时有偏航和屈膝时也保持脚掌锚点。
                float x = blended.x, y = blended.y, z = blended.z, w = blended.w;
                work.set((float) Math.atan2(w * x + y * z, .5f - x * x - y * y),
                        (float) Math.asin(Math.max(-1, Math.min(1, 2 * (w * y - z * x)))),
                        (float) Math.atan2(w * z + x * y, .5f - y * y - z * z));
                write3(joint, 0, work);
            }
    }

    private static void write3(Bone b, int channel, Vector3f value) {
        b.setter.set(channel, value.x);
        b.setter.set(channel + 1, value.y);
        b.setter.set(channel + 2, value.z);
    }

    int rememberFinal() {
        if (!painted) return 0;
        if (paintPelvis)
            finalPelvis.set(pelvis.pose.getPositionX(), pelvis.pose.getPositionY(), pelvis.pose.getPositionZ());
        for (int s = 0; s < 2; s++)
            if ((paintSides & (1 << s)) != 0) for (int i = 0; i < legs[s].writes(); i++) {
                var leg = legs[s];
                var b = leg.bone(i).pose;
                leg.expected[i].set(b.getRotationX(), b.getRotationY(), b.getRotationZ());
            }
        return ((paintSides & 1) == 0 ? 0 : legs[0].writes()) + ((paintSides & 2) == 0 ? 0 : legs[1].writes()) + (paintPelvis ? 1 : 0);
    }

    String lateWrite() {
        if (!painted) return "";
        if (paintPelvis && !work.set(pelvis.pose.getPositionX(), pelvis.pose.getPositionY(), pelvis.pose.getPositionZ()).equals(finalPelvis, .00001f))
            return pelvis.name;
        for (int s = 0; s < 2; s++)
            if ((paintSides & (1 << s)) != 0) for (int i = 0; i < legs[s].writes(); i++) {
                var leg = legs[s];
                var b = leg.bone(i).pose;
                if (!work.set(b.getRotationX(), b.getRotationY(), b.getRotationZ()).equals(leg.expected[i], .00001f))
                    return leg.bone(i).name;
            }
        return "";
    }

    public void restore() {
        if (!painted) return;
        painted = false;
        if (paintPelvis) write3(pelvis, 3, savedPelvis);
        for (int s = 0; s < 2; s++)
            if ((paintSides & (1 << s)) != 0)
                for (int i = 0; i < legs[s].writes(); i++) write3(legs[s].bone(i), 0, legs[s].saved[i]);
    }
}
