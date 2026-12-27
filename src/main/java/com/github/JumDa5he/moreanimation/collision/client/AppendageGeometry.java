package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.render.BoneGeometry;
import com.github.JumDa5he.moreanimation.collision.AppendageNames;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.Cube;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;


/**
 * 仅绑定时从模型取得相对自身枢轴的顶点，单位为模型像素。
 */
final class AppendageGeometry {
    final Vector3f pivot;
    private final Vector3f up = new Vector3f(0, 1, 0);

    /**
     * 中置枢轴的耳骨要利用绑定姿态判定哪一端朝上。
     */
    private void bindUp(float x, float y, float z, boolean nativeModel) {
        new Quaternionf().rotationZYX(z, y, x).conjugate().transform(up.set(0, nativeModel ? -1 : 1, 0));
    }

    float towardsTip(Vector3f dir) {
        return up.dot(dir);
    }

    final List<Vector3f> vertices = new ArrayList<>();

    private AppendageGeometry(Vector3f pivot) {
        this.pivot = pivot;
    }

    private void add(Vector3f v) {
        if (v.isFinite() && v.lengthSquared() < 96 * 96) vertices.add(v);
    }

    static AppendageGeometry gecko(AnimatedGeoBone bone) {
        var result = new AppendageGeometry(new Vector3f(bone.getPivotX(), bone.getPivotY(), bone.getPivotZ()));
        var r = bone.geoBone().rotation();
        result.bindUp(r.x(), r.y(), r.z(), false);
        var mesh = bone.geoBone().cubes();
        for (int i = 0; i < mesh.getCubeCount(); i++) {
            for (int j = 0; j < 8; j++) {
                var v = BoneGeometry.corner(mesh, i, j, new Vector3f());
                result.add(v.mul(16).sub(result.pivot));
            }
        }
        return result;
    }

    static AppendageGeometry raw(String name, float x, float y, float z, double[] rotation, Cube[] cubes) {
        if (!AppendageNames.candidate(name)) return null;
        var result = new AppendageGeometry(new Vector3f(x, y, z));
        if (rotation != null && rotation.length == 3) result.bindUp((float) Math.toRadians(-rotation[0]),
                (float) Math.toRadians(-rotation[1]), (float) Math.toRadians(rotation[2]), false);
        if (cubes == null) return result;
        var rot = new Quaternionf();
        var pivot = new Vector3f();
        for (var cube : cubes) {
            var o = cube.getOrigin();
            var s = cube.getSize();
            var r = cube.getRotation();
            if (o == null || s == null || o.length != 3 || s.length != 3) continue;
            rot.identity();
            pivot.zero();
            if (r != null && r.length == 3 && (r[0] != 0 || r[1] != 0 || r[2] != 0)) {
                var p = cube.getPivot();
                if (p == null || p.length != 3) continue;
                pivot.set((float) -p[0], (float) p[1], (float) p[2]);
                rot.rotationZYX((float) Math.toRadians(r[2]), (float) Math.toRadians(-r[1]), (float) Math.toRadians(-r[0]));
            }
            float pad = cube.getInflate() == null ? 0 : cube.getInflate().floatValue();
            for (int j = 0; j < 8; j++) {
                var v = new Vector3f((float) -(o[0] + ((j & 1) == 0 ? -pad : s[0] + pad)),
                        (float) (o[1] + ((j & 2) == 0 ? -pad : s[1] + pad)), (float) (o[2] + ((j & 4) == 0 ? -pad : s[2] + pad)));
                result.add(v.sub(pivot).rotate(rot).add(pivot).sub(result.pivot));
            }
        }
        return result;
    }

    static AppendageGeometry archived(String name, GroomingYsm.Shape shape, com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone live) {
        if (!AppendageNames.candidate(name)) return null;
        var result = new AppendageGeometry(shape.pivot());
        if (live != null) result.bindUp(live.getRotationX(), live.getRotationY(), live.getRotationZ(), false);
        for (var cube : shape.cubes())
            for (var corner : cube) result.add(new Vector3f(corner).mul(16).sub(result.pivot));
        return result;
    }

    static AppendageGeometry nativePart(BedrockPart bone, IdentityHashMap<BedrockPart, String> names, ContactBones.Cubes reader) {
        var at = new Vector3f();
        var ancestor = bone;
        for (int i = 0; i < 128 && ancestor != null; i++, ancestor = ancestor.parent)
            at.add(ancestor.x, ancestor.y, ancestor.z);
        var result = new AppendageGeometry(at);
        result.bindUp(bone.initRotX, bone.initRotY, bone.initRotZ, true);
        result.nativeMesh(bone, names, reader, new Matrix4f(), 0);
        return result;
    }

    /**
     * 旧酒狐模型的耳和尾把方块放在 bone80 等无语义装饰子骨上，合并进其有语义的父骨。
     */
    private void nativeMesh(BedrockPart b, IdentityHashMap<BedrockPart, String> names, ContactBones.Cubes reader, Matrix4f matrix, int depth) {
        var boxes = new ArrayList<ContactBones.Box>();
        reader.read(b, names, boxes);
        for (var box : boxes) {
            var lo = box.min();
            var hi = box.max();
            for (int j = 0; j < 8; j++) {
                var v = new Vector3f((j & 1) == 0 ? lo.x : hi.x, (j & 2) == 0 ? lo.y : hi.y, (j & 4) == 0 ? lo.z : hi.z);
                add(matrix.transformPosition(v.mul(16)));
            }
        }
        if (depth >= 4) return;
        for (var child : b.children) {
            String name = names.get(child);
            if (name != null && name.matches("(?i)bone[0-9]*")) {
                var local = new Matrix4f(matrix).translate(child.x, child.y, child.z).rotateZYX(child.initRotZ, child.initRotY, child.initRotX);
                nativeMesh(child, names, reader, local, depth + 1);
            }
        }
    }
}
