package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.Cube;
import org.joml.Vector3f;

import java.util.function.Function;

/**
 * 鞋面和鞋底的实际范围。只在模型绑定时查找横向宽、沿脚掌延伸的方块，排除鞋扣和小饰品。
 */
record FootGeometry(float x0, float y0, float z0, float x1, float y1, float z1) {
    float x() {
        return (x0 + x1) * .5f;
    }

    float y() {
        return (y0 + y1) * .5f;
    }

    float z() {
        return (z0 + z1) * .5f;
    }

    record Anchor(String carrier, FootGeometry shoe) {
        /**
         * 模型空间里的足底中心，单位是格。由承载鞋面的真实最终矩阵转换到世界空间。
         */
        Vector3f sole() {
            return new Vector3f(shoe.x() / 16, shoe.y0() / 16, shoe.z() / 16);
        }
    }

    static Anchor resolve(String side, String knee, String ankle, float ax, float ay, float az,
                          Function<String, FootGeometry> geometry, Function<String, String> parent) {
        if (ankle != null) {
            var shoe = geometry.apply(ankle);
            if (shoe != null) return new Anchor(ankle, shoe);
            for (String name : new String[]{side + "Shoe", side + "Foot_Default", side + "Foot_Defaut", side + "FootH2"}) {
                shoe = geometry.apply(name);
                if (shoe == null || !shoe.near(ax, ay, az)) continue;
                // 只允许真实的踝关节后代作为独立鞋骨，资源父链异常时安全跳过。
                String n = name;
                for (int depth = 0; n != null && !n.isEmpty() && depth < 128; depth++, n = parent.apply(n)) {
                    if (n.equals(ankle)) return new Anchor(name, shoe);
                }
            }
        }
        var shoe = geometry.apply(knee);
        // 独立脚骨可能只是远处的空定位器。鞋面实际烘焙在小腿上时，两个系统都沿用小腿矩阵。
        return shoe != null && (ankle == null || shoe.near(ax, ay, az) || ay < shoe.y0 - 3 * (shoe.x1 - shoe.x0))
                ? new Anchor(knee, shoe) : null;
    }

    private static boolean shin(String name) {
        return name.endsWith("LowerLeg") || name.endsWith("Shin");
    }

    private static boolean relevant(String name) {
        return name.endsWith("Foot") || shin(name) || switch (name) {
            case "LeftShoe", "RightShoe", "LeftFoot_Default", "RightFoot_Default", "LeftFoot_Defaut",
                 "RightFoot_Defaut",
                 "LeftFootH2", "RightFootH2" -> true;
            default -> false;
        };
    }

    private static FootGeometry include(String name, float px, float py, float pz, FootGeometry old,
                                        float x, float y, float z, float w, float h, float d) {
        if (!(w > .4f && w < 20 && d >= w * .47f && d <= w * 3 && h > .06f && h <= w * .72f)
                || Math.abs(px - x) > w * .70f || Math.abs(pz - z) > w * 1.6f) return old;
        if (shin(name) ? py - y <= w * 1.25f || py - y > 40 : Math.abs(py - y) > w * 1.5f) return old;
        float a = x - w * .5f, b = y - h * .5f, c = z - d * .5f, f = x + w * .5f, g = y + h * .5f, k = z + d * .5f;
        return old == null ? new FootGeometry(a, b, c, f, g, k) : new FootGeometry(Math.min(a, old.x0), Math.min(b, old.y0),
                Math.min(c, old.z0), Math.max(f, old.x1), Math.max(g, old.y1), Math.max(k, old.z1));
    }

    private static boolean aligned(Vector3f x, Vector3f y, Vector3f z) {
        return Math.abs(x.y) + Math.abs(x.z) + Math.abs(y.x) + Math.abs(y.z) + Math.abs(z.x) + Math.abs(z.y) < .00003f;
    }

    boolean near(float ax, float ay, float az) {
        float breadth = x1 - x0;
        return Math.abs(ax - x()) <= breadth * .8f && Math.abs(ay - y()) <= breadth * 1.5f && Math.abs(az - z()) <= breadth * 1.55f;
    }

    static FootGeometry gecko(String name, AnimatedGeoBone b) {
        if (!relevant(name)) return null;
        var mesh = b.geoBone().cubes();
        FootGeometry best = null;
        for (int i = 0; i < mesh.getCubeCount(); i++) {
            var p = mesh.position(i);
            var x = mesh.dx(i);
            var y = mesh.dy(i);
            var z = mesh.dz(i);
            if (!aligned(x, y, z)) continue;
            best = include(name, b.getPivotX(), b.getPivotY(), b.getPivotZ(), best, p.x * 16 + x.x * 8, p.y * 16 + y.y * 8,
                    p.z * 16 + z.z * 8, Math.abs(x.x) * 16, Math.abs(y.y) * 16, Math.abs(z.z) * 16);
        }
        return best;
    }

    static FootGeometry raw(String name, float px, float py, float pz, Cube[] cubes) {
        if (!relevant(name) || cubes == null) return null;
        FootGeometry best = null;
        for (var cube : cubes) {
            var o = cube.getOrigin();
            var s = cube.getSize();
            var r = cube.getRotation();
            if (o == null || s == null || o.length != 3 || s.length != 3) continue;
            if (r != null && (r.length != 3 || r[0] != 0 || r[1] != 0 || r[2] != 0)) continue;
            float inflate = cube.getInflate() == null ? 0 : 2 * cube.getInflate().floatValue();
            best = include(name, px, py, pz, best, (float) -(o[0] + s[0] * .5), (float) (o[1] + s[1] * .5),
                    (float) (o[2] + s[2] * .5), (float) s[0] + inflate, (float) s[1] + inflate, (float) s[2] + inflate);
        }
        return best;
    }

    static FootGeometry archived(String name, GroomingYsm.Shape shape) {
        if (!relevant(name)) return null;
        FootGeometry best = null;
        var p = shape.pivot();
        var x = new Vector3f();
        var y = new Vector3f();
        var z = new Vector3f();
        for (var c : shape.cubes()) {
            if (c.length != 8) continue;
            x.set(c[1]).sub(c[0]);
            y.set(c[2]).sub(c[0]);
            z.set(c[4]).sub(c[0]);
            if (!aligned(x, y, z)) continue;
            best = include(name, p.x, p.y, p.z, best, 8 * (c[0].x + c[7].x), 8 * (c[0].y + c[7].y), 8 * (c[0].z + c[7].z),
                    Math.abs(x.x) * 16, Math.abs(y.y) * 16, Math.abs(z.z) * 16);
        }
        return best;
    }

    static FootGeometry nativeShoe(java.util.List<ContactBones.Box> boxes) {
        FootGeometry best = null;
        for (var b : boxes) {
            var a = b.min();
            var v = b.max();
            best = include("Foot", 0, 0, 0, best, 8 * (a.x + v.x), 8 * (a.y + v.y), 8 * (a.z + v.z),
                    (v.x - a.x) * 16, (v.y - a.y) * 16, (v.z - a.z) * 16);
        }
        return best;
    }
}
