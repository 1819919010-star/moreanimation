package com.github.JumDa5he.moreanimation.collision.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** 三类判定形状都在单位立方体内。只用外包范围排除明显错开的射线，最终仍精确求交。 */
record BoneHitBounds(float x, float y, float z, float rx, float ry, float rz) {
    static BoneHitBounds of(float px, float py, float pz, Matrix4fc m) {
        return new BoneHitBounds(px + m.m30(), py + m.m31(), pz + m.m32(),
                Math.abs(m.m00()) + Math.abs(m.m10()) + Math.abs(m.m20()),
                Math.abs(m.m01()) + Math.abs(m.m11()) + Math.abs(m.m21()),
                Math.abs(m.m02()) + Math.abs(m.m12()) + Math.abs(m.m22()));
    }

    /** 直接从父链末端投影。轴分量分别取绝对值，兼容旋转、镜像及不均匀缩放。 */
    boolean nearRay(Matrix4f m, double ox, double oy, double oz, Vec3 dir, double reach) {
        ox -= m.m00()*x + m.m10()*y + m.m20()*z + m.m30();
        oy -= m.m01()*x + m.m11()*y + m.m21()*z + m.m31();
        oz -= m.m02()*x + m.m12()*y + m.m22()*z + m.m32();
        double t = Math.max(0, Math.min(reach, -(ox * dir.x + oy * dir.y + oz * dir.z)));
        ox += t * dir.x;
        oy += t * dir.y;
        oz += t * dir.z;
        double dx = Math.abs(m.m00())*rx + Math.abs(m.m10())*ry + Math.abs(m.m20())*rz;
        double dy = Math.abs(m.m01())*rx + Math.abs(m.m11())*ry + Math.abs(m.m21())*rz;
        double dz = Math.abs(m.m02())*rx + Math.abs(m.m12())*ry + Math.abs(m.m22())*rz;
        return ox*ox + oy*oy + oz*oz <= (dx*dx + dy*dy + dz*dz) * 1.00001 + .00001;
    }
}
