package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.Cube;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;

/**
 * 绑定时识别腕部的实际掌块，模型坐标单位为像素。
 */
record PalmGeometry(float x, float y, float z, float radius) {
    interface Joint {
        String name();

        String parent();

        float x();

        float y();

        float z();

        boolean hasMesh();

        PalmGeometry palm();
    }

    record Anchor<T extends Joint>(T bone, PalmGeometry point) {
    }

    /**
     * 命中与手臂解算共用腕点。只在缺少正常掌块时查找手腕附近的子骨或前臂末端。
     */
    static <T extends Joint> Anchor<T> distal(Map<String, T> bones, String side, T upper, T forearm) {
        var locator = bones.get(side + "HandLocator");
        if (locator == null || upper == null || forearm == null) return null;
        Joint ancestor = locator;
        for (int i = 0; i < 8 && ancestor != null && ancestor != forearm; i++) ancestor = bones.get(ancestor.parent());
        if (ancestor != forearm) return null;
        float length = Vector3f.distance(upper.x(), upper.y(), upper.z(), forearm.x(), forearm.y(), forearm.z());
        float lower = Vector3f.distance(forearm.x(), forearm.y(), forearm.z(), locator.x(), locator.y(), locator.z());
        if (!(length > 1 && lower > length * .35f && lower < length * 1.85f)) return null;
        T best = null;
        float nearest = Float.POSITIVE_INFINITY;
        for (var child : bones.values()) {
            var p = child.palm();
            if (!forearm.name().equals(child.parent()) || p == null || p.radius > length * .43f) continue;
            float d = Vector3f.distance(p.x, p.y, p.z, locator.x(), locator.y(), locator.z());
            if (d < p.radius && d < nearest) {
                best = child;
                nearest = d;
            }
        }
        if (best != null) {
            var region = side.equals("Left") ? HitRegion.LEFT_HAND : HitRegion.RIGHT_HAND;
            // 自定义的掌块名沿用父前臂的协议编号与坐标系，不接受网络传来的任意骨名。
            return new Anchor<>(ActivePushPullTarget.boneId(region, best.name()) >= 0 ? best : forearm, best.palm());
        }
        // 有些袖口和手掌合为一个网格。此时仅在空手骨明显偏离、定位点仍位于真实前臂范围内时回退。
        var hand = bones.get(side + "Hand");
        if (hand == null || hand.hasMesh() || !forearm.hasMesh() ||
                Vector3f.distance(forearm.x(), forearm.y(), forearm.z(), hand.x(), hand.y(), hand.z()) < length * 1.85f)
            return null;
        return new Anchor<>(forearm, new PalmGeometry(locator.x(), locator.y(), locator.z(), Math.min(length, lower) * .26f));
    }

    /**
     * 前臂掌块必须覆盖实际腕点，并且比腕骨自身携带的方块更接近完整手掌。
     */
    boolean coversWrist(float wx, float wy, float wz, PalmGeometry wristMesh) {
        float dx = wx - x, dy = wy - y, dz = wz - z;
        return dx * dx + dy * dy + dz * dz < radius * radius * .85f * .85f
                && (wristMesh == null || wristMesh.radius < radius * .8f);
    }

    private static boolean fore(String name) {
        return name != null && (name.endsWith("ForeArm") || name.endsWith("LowerArm"));
    }

    private static boolean relevant(String name) {
        return fore(name) || name.endsWith("Hand") || name.endsWith("Wrist") || name.startsWith("Wrist");
    }

    private static PalmGeometry consider(String name, float px, float py, float pz, PalmGeometry best,
                                         float x, float y, float z, float w, float h, float d) {
        float lo = Math.min(w, Math.min(h, d)), hi = Math.max(w, Math.max(h, d));
        if (!(lo > .22f && hi < 24 && hi <= lo * 1.58f)) return best;
        float dx = x - px, dy = y - py, dz = z - pz;
        if (fore(name)) {
            if (-dy < hi * 1.35f || -dy > 36 || dx * dx + dz * dz > hi * hi * .96f) return best;
        } else if (dx * dx + dy * dy + dz * dz > hi * hi) return best;
        if (best != null && (best.radius > lo * .5f || best.radius == lo * .5f && best.y <= y)) return best;
        return new PalmGeometry(x, y, z, lo * .5f);
    }

    static PalmGeometry gecko(String name, AnimatedGeoBone b) {
        if (!relevant(name) && (b.geoBone().parent() == null || !fore(b.geoBone().parent().name()))) return null;
        var mesh = b.geoBone().cubes();
        PalmGeometry best = null;
        for (int i = 0; i < mesh.getCubeCount(); i++) {
            var p = mesh.position(i);
            var x = mesh.dx(i);
            var y = mesh.dy(i);
            var z = mesh.dz(i);
            best = consider(name, b.getPivotX(), b.getPivotY(), b.getPivotZ(), best,
                    p.x() * 16 + 8 * (x.x() + y.x() + z.x()), p.y() * 16 + 8 * (x.y() + y.y() + z.y()),
                    p.z() * 16 + 8 * (x.z() + y.z() + z.z()), x.length() * 16, y.length() * 16, z.length() * 16);
        }
        return best;
    }

    static PalmGeometry raw(String name, String parent, float px, float py, float pz, Cube[] cubes) {
        if (!(relevant(name) || fore(parent)) || cubes == null) return null;
        PalmGeometry best = null;
        var center = new Vector3f();
        var rotation = new Quaternionf();
        for (var cube : cubes) {
            var o = cube.getOrigin();
            var s = cube.getSize();
            var r = cube.getRotation();
            if (o == null || s == null || o.length != 3 || s.length != 3) continue;
            center.set((float) -(o[0] + s[0] * .5), (float) (o[1] + s[1] * .5), (float) (o[2] + s[2] * .5));
            if (r != null && r.length == 3 && (r[0] != 0 || r[1] != 0 || r[2] != 0)) {
                var pivot = cube.getPivot();
                if (pivot == null || pivot.length != 3) continue;
                float x = (float) -pivot[0], y = (float) pivot[1], z = (float) pivot[2];
                // 与 TLM 烘焙几何相同，先镜像 X，再围绕方块自身枢轴按 ZYX 转动。
                rotation.rotationZYX((float) Math.toRadians(r[2]), (float) Math.toRadians(-r[1]), (float) Math.toRadians(-r[0]));
                center.sub(x, y, z).rotate(rotation).add(x, y, z);
            }
            float inflate = cube.getInflate() == null ? 0 : 2 * cube.getInflate().floatValue();
            best = consider(name, px, py, pz, best, center.x, center.y, center.z, (float) s[0] + inflate, (float) s[1] + inflate, (float) s[2] + inflate);
        }
        return best;
    }

    static PalmGeometry archived(String name, GroomingYsm.Shape shape) {
        if (!relevant(name) && !fore(shape.parent())) return null;
        PalmGeometry best = null;
        var p = shape.pivot();
        for (Vector3f[] c : shape.cubes()) {
            if (c.length != 8) continue;
            best = consider(name, p.x, p.y, p.z, best, 8 * (c[0].x + c[7].x), 8 * (c[0].y + c[7].y), 8 * (c[0].z + c[7].z),
                    c[0].distance(c[1]) * 16, c[0].distance(c[2]) * 16, c[0].distance(c[4]) * 16);
        }
        return best;
    }
}
