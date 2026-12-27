package com.github.JumDa5he.moreanimation.client.retch;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.*;

/** 只保存真实嘴部网格的口沿和头盒，不修改模型，也不把头部枢轴猜成嘴。 */
public final class RetchMouthGeometry {
    public static final float SURFACE_OFFSET = .12f / 16f;
    public static final float HEAD_CLEARANCE_DISTANCE = .4f;
    private static final float STREAM_CLEARANCE_RADIUS = RetchTuning.STREAM_WIDTH * .5f;
    public record Shape(String name, String parent, Vector3f pivot, List<Vector3f[]> cubes) {}
    public record Profile(String mouth, String head, List<String> chain, Vector3f lip, List<Matrix4f> headBoxes) {}
    private RetchMouthGeometry() {}

    public static Map<String, Shape> shapes(AnimatedGeoModel model) {
        Map<String, Shape> shapes = new HashMap<>();
        for (var bone : model.bones().values()) {
            String name = bone.getName();
            List<Vector3f[]> cubes = new ArrayList<>();
            if (name.equals("Head") || name.equals("Mouth_surprise") || name.equals("jingya")) {
                var mesh = bone.geoBone().cubes();
                for (int i = 0; i < mesh.getCubeCount() && i < 256; i++) {
                    Vector3f[] corners = new Vector3f[8];
                    for (int k = 0; k < corners.length; k++) {
                        Vector3f point = new Vector3f(mesh.position(i));
                        if ((k & 1) != 0) point.add(mesh.dx(i));
                        if ((k & 2) != 0) point.add(mesh.dy(i));
                        if ((k & 4) != 0) point.add(mesh.dz(i));
                        corners[k] = point;
                    }
                    cubes.add(corners);
                }
            }
            shapes.put(name, new Shape(name, bone.geoBone().parent() == null ? "" : bone.geoBone().parent().name(),
                    new Vector3f(bone.getPivotX(), bone.getPivotY(), bone.getPivotZ()), List.copyOf(cubes)));
        }
        return Map.copyOf(shapes);
    }

    public static Profile inspect(Map<String, Shape> shapes) {
        if (shapes == null) return null;
        Shape head = shapes.get("Head");
        if (head == null || head.cubes().isEmpty()) return null;
        Shape mouth = shapes.get("Mouth_surprise");
        if (mouth == null || mouth.cubes().isEmpty()) mouth = shapes.get("jingya");
        if (mouth == null || mouth.cubes().isEmpty()) return null;
        LinkedList<String> chain = new LinkedList<>();
        Shape bone = mouth;
        Set<String> visited = new HashSet<>();
        while (bone != null) {
            if (!visited.add(bone.name()) || chain.size() >= 128 || bone.name().equalsIgnoreCase("fox")) return null;
            chain.addFirst(bone.name());
            if (bone.parent().isEmpty()) break;
            bone = shapes.get(bone.parent());
            if (bone == null) return null;
        }
        if (!chain.contains(head.name())) return null;
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        for (Vector3f[] cube : mouth.cubes()) for (Vector3f point : cube) { min.min(point); max.max(point); }
        float width = max.x - min.x, height = max.y - min.y;
        if (!min.isFinite() || !max.isFinite() || width <= .002f || height <= .002f || width > .8f || height > .8f) return null;
        // 烘焙立方体已经是格单位；口点取下唇内侧，再略向脸外偏移，避免把黑色描边当发射面。
        Vector3f lip = new Vector3f((min.x + max.x) * .5f, min.y + height * .18f, min.z - SURFACE_OFFSET);
        List<Matrix4f> headBoxes = new ArrayList<>();
        for (Vector3f[] cube : head.cubes()) {
            if (cube.length != 8) continue;
            Vector3f x = new Vector3f(cube[1]).sub(cube[0]);
            Vector3f y = new Vector3f(cube[2]).sub(cube[0]);
            Vector3f z = new Vector3f(cube[4]).sub(cube[0]);
            Matrix4f basis = new Matrix4f().m00(x.x).m01(x.y).m02(x.z)
                    .m10(y.x).m11(y.y).m12(y.z).m20(z.x).m21(z.y).m22(z.z)
                    .m30(cube[0].x).m31(cube[0].y).m32(cube[0].z);
            if (Math.abs(basis.determinant()) > 1e-12f) headBoxes.add(basis.invert());
        }
        return headBoxes.isEmpty() ? null : new Profile(mouth.name(), head.name(), List.copyOf(chain), lip, List.copyOf(headBoxes));
    }

    /** 口沿仍来自真实嘴面；微小外偏移在世界空间保证液流半宽，不随小模型缩到脸内。 */
    public static Vec3 mouthWorld(Profile profile, Matrix4f mouthTransform) {
        Vector3f surface = mouthTransform.transformPosition(new Vector3f(profile.lip()).add(0, 0, SURFACE_OFFSET));
        Vec3 worldSurface = EffectRenderContext.world(surface);
        Vec3 oldOffset = EffectRenderContext.world(mouthTransform.transformPosition(new Vector3f(profile.lip())));
        Vector3f normal = mouthTransform.normal(new Matrix3f()).transform(new Vector3f(0, 0, -1));
        Vec3 outward = EffectRenderContext.world(new Vector3f(surface).add(normal)).subtract(worldSurface);
        if (!Double.isFinite(outward.lengthSqr()) || outward.lengthSqr() < 1e-12) return null;
        double offset = Math.max(STREAM_CLEARANCE_RADIUS + .002, oldOffset.distanceTo(worldSurface));
        // 法线只用于口沿的表面外偏移；液流速度仍由共享逻辑固定为世界向下。
        return worldSurface.add(outward.normalize().scale(offset));
    }

    /** 烘焙模型正面朝负 Z，局部负 X 是正面观察者的右侧；只用于并排位置，不参与速度。 */
    public static Vec3 mouthSide(Matrix4f mouthTransform) {
        Vector3f direction = mouthTransform.transformDirection(new Vector3f(-1, 0, 0));
        Vec3 worldDirection = EffectRenderContext.world(direction)
                .subtract(EffectRenderContext.world(new Vector3f()));
        return Double.isFinite(worldDirection.lengthSqr()) && worldDirection.lengthSqr() > 1e-12
                ? worldDirection.normalize() : Vec3.ZERO;
    }

    /** 用世界竖直落线检查自己的头部；无法安全下落时暂停，绝不改成沿脸方向喷射。 */
    public static boolean headBlocks(Profile profile, Matrix4f headTransform, Vec3 worldMouth) {
        if (!headTransform.isFinite() || Math.abs(headTransform.determinant()) < 1e-10f) return true;
        Matrix4f inverse = new Matrix4f(headTransform).invert();
        Vector3f a = inverse.transformPosition(EffectRenderContext.rendered(worldMouth));
        Vector3f b = inverse.transformPosition(EffectRenderContext.rendered(worldMouth.add(0, -HEAD_CLEARANCE_DISTANCE, 0)));
        Vector3f dx = inverse.transformPosition(EffectRenderContext.rendered(worldMouth.add(STREAM_CLEARANCE_RADIUS, 0, 0))).sub(a);
        Vector3f dy = inverse.transformPosition(EffectRenderContext.rendered(worldMouth.add(0, STREAM_CLEARANCE_RADIUS, 0))).sub(a);
        Vector3f dz = inverse.transformPosition(EffectRenderContext.rendered(worldMouth.add(0, 0, STREAM_CLEARANCE_RADIUS))).sub(a);
        for (Matrix4f box : profile.headBoxes()) {
            Vector3f from = box.transformPosition(new Vector3f(a));
            Vector3f to = box.transformPosition(new Vector3f(b));
            Vector3f x = box.transformDirection(new Vector3f(dx));
            Vector3f y = box.transformDirection(new Vector3f(dy));
            Vector3f z = box.transformDirection(new Vector3f(dz));
            // 安全区包含液流半宽，不能只有中心线在脸外而液流边缘仍穿进头部。
            Vector3f padding = new Vector3f((float) Math.sqrt(x.x*x.x+y.x*y.x+z.x*z.x),
                    (float) Math.sqrt(x.y*x.y+y.y*y.y+z.y*z.y), (float) Math.sqrt(x.z*x.z+y.z*y.z+z.z*z.z));
            if (crossesBox(from, to, padding)) return true;
        }
        return false;
    }

    private static boolean crossesBox(Vector3f a, Vector3f b, Vector3f padding) {
        float low = 0, high = 1;
        for (int axis = 0; axis < 3; axis++) {
            float from = a.get(axis), delta = b.get(axis) - from;
            float minimum = .001f - padding.get(axis), maximum = .999f + padding.get(axis);
            if (Math.abs(delta) < 1e-7f) { if (from <= minimum || from >= maximum) return false; continue; }
            float enter = (minimum - from) / delta, exit = (maximum - from) / delta;
            if (enter > exit) { float swap = enter; enter = exit; exit = swap; }
            low = Math.max(low, enter); high = Math.min(high, exit);
            if (low >= high) return false;
        }
        return high > .001f && low < 1;
    }
}
