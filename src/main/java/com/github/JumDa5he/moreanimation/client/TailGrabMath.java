package com.github.JumDa5he.moreanimation.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** 旧玩尾巴的投影与固定平面数学；不推进弹簧，也不改变服务端角度协议。 */
public final class TailGrabMath {
    public record Ray(Vec3 origin, Vec3 direction) {}

    private TailGrabMath() {}

    public static Ray ray(Matrix4f inverseProjection, Matrix4f inverseView, Vec3 camera,
                          double x, double y, int width, int height) {
        if (width <= 0 || height <= 0 || !Double.isFinite(x + y)) return null;
        float nx = (float)(x / width * 2 - 1), ny = (float)(1 - y / height * 2);
        Vec3 near = unproject(inverseProjection, inverseView, camera, nx, ny, -1);
        Vec3 far = unproject(inverseProjection, inverseView, camera, nx, ny, 1);
        if (near == null || far == null || far.distanceToSqr(near) < 1e-12) return null;
        return new Ray(near, far.subtract(near).normalize());
    }

    private static Vec3 unproject(Matrix4f projection, Matrix4f view, Vec3 camera,
                                  float x, float y, float z) {
        Vector4f v = projection.transform(new Vector4f(x, y, z, 1));
        if (!v.isFinite() || Math.abs(v.w) < 1e-8) return null;
        v.div(v.w); view.transform(v);
        if (!v.isFinite() || Math.abs(v.w) < 1e-8) return null;
        return camera.add(v.x / v.w, v.y / v.w, v.z / v.w);
    }

    public static Vec3 plane(Ray ray, Vec3 point, Vec3 normal) {
        if (ray == null || point == null || normal == null) return null;
        double dot = ray.direction.dot(normal);
        if (!Double.isFinite(dot) || Math.abs(dot) < 1e-6) return null;
        double distance = point.subtract(ray.origin).dot(normal) / dot;
        return Double.isFinite(distance) && distance >= 0 && distance <= 12
                ? ray.origin.add(ray.direction.scale(distance)) : null;
    }

    /** 与梳毛相同的双面三角形求交，返回射线距离；不把宽容包围盒当成真实表面。 */
    public static double triangle(Ray ray, Vec3 a, Vec3 b, Vec3 c) {
        if (ray == null) return Double.POSITIVE_INFINITY;
        Vec3 e1 = b.subtract(a), e2 = c.subtract(a), cross = ray.direction.cross(e2);
        double det = e1.dot(cross);
        if (!Double.isFinite(det) || Math.abs(det) < 1e-10) return Double.POSITIVE_INFINITY;
        Vec3 relative = ray.origin.subtract(a);
        double u = relative.dot(cross) / det;
        if (u < -1e-7 || u > 1.0000001) return Double.POSITIVE_INFINITY;
        Vec3 side = relative.cross(e1);
        double v = ray.direction.dot(side) / det;
        if (v < -1e-7 || u + v > 1.0000001) return Double.POSITIVE_INFINITY;
        double distance = e2.dot(side) / det;
        return Double.isFinite(distance) && distance >= 0 && distance <= 12
                ? distance : Double.POSITIVE_INFINITY;
    }

    public static float interpolate(float previous, float current, float partial) {
        float t = Float.isFinite(partial) ? Math.max(0, Math.min(1, partial)) : 0;
        return previous + (current - previous) * t;
    }
}
