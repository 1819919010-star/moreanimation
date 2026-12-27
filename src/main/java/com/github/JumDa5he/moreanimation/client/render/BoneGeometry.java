package com.github.JumDa5he.moreanimation.client.render;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.render.built.GeoMesh;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 共享定位骨变换与烘焙网格角点，保留各模型后端自己的可见性和命中规则。
 */
public final class BoneGeometry {
    private BoneGeometry() {
    }

    public static void append(Matrix4f matrix, ILocationBone bone) {
        float x = bone.getPivotX() / 16, y = bone.getPivotY() / 16, z = bone.getPivotZ() / 16;
        matrix.translate(x - bone.getPositionX() / 16, y + bone.getPositionY() / 16, z + bone.getPositionZ() / 16)
                .rotateZYX(bone.getRotationZ(), bone.getRotationY(), bone.getRotationX())
                .scale(bone.getScaleX(), bone.getScaleY(), bone.getScaleZ())
                .translate(-x, -y, -z);
    }

    /**
     * 保留实际网格的三个方向，不能将旋转后的立方体简化为轴对齐边长。
     */
    public static Vector3f corner(GeoMesh mesh, int cube, int corner, Vector3f output) {
        output.set(mesh.position(cube));
        if ((corner & 1) != 0) output.add(mesh.dx(cube));
        if ((corner & 2) != 0) output.add(mesh.dy(cube));
        if ((corner & 4) != 0) output.add(mesh.dz(cube));
        return output;
    }

    public static Vector3f[] corners(GeoMesh mesh, int cube) {
        var points = new Vector3f[8];
        for (int i = 0; i < points.length; i++) points[i] = corner(mesh, cube, i, new Vector3f());
        return points;
    }

    public static void bounds(GeoMesh mesh, Vector3f min, Vector3f max) {
        min.set(Float.POSITIVE_INFINITY);
        max.set(Float.NEGATIVE_INFINITY);
        var point = new Vector3f();
        for (int i = 0; i < mesh.getCubeCount(); i++) {
            for (int k = 0; k < 8; k++) {
                corner(mesh, i, k, point);
                min.min(point);
                max.max(point);
            }
        }
    }
}
