package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.groom.GroomingClient.Hit;
import com.github.JumDa5he.moreanimation.groom.GroomingClient.Surface;
import net.minecraft.world.phys.Vec3;
import org.joml.Intersectiond;
import org.joml.Vector3d;
import org.joml.Vector4d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 同一条射线先检查实际表面，再检查加宽的耳朵投影。不可刷的近处表面仍然能遮住远处的刷点。
 */
final class GroomingPicker {
    private static final int[][] FACES = {
            {0, 2, 6, 4}, {1, 5, 7, 3}, {0, 4, 5, 1},
            {2, 3, 7, 6}, {0, 1, 3, 2}, {4, 6, 7, 5}
    };
    private static final int TOP = 3;

    private final Vec3 origin, direction;
    private final Predicate<Vec3> visible;
    private final Vector3d edge1 = new Vector3d(), edge2 = new Vector3d();
    private final Vector3d cross = new Vector3d(), offset = new Vector3d();
    private double nearest;
    private Hit hit;
    private boolean allowed;

    private GroomingPicker(Vec3 origin, Vec3 direction, double nearest, Predicate<Vec3> visible) {
        this.origin = origin;
        this.direction = direction;
        this.nearest = nearest;
        this.visible = visible;
    }

    static Hit pick(List<Surface> surfaces, Vec3 origin, Vec3 direction, double limit, String stroke, Predicate<Vec3> visible) {
        var picker = new GroomingPicker(origin, direction, limit, visible);
        for (var surface : surfaces) picker.scan(surface, surface.corners(), false);
        var centers = earCenters(surfaces);
        if (!centers.isEmpty()) {
            for (var surface : surfaces) {
                Vec3 center = centers.get(surface.part());
                if (center != null) picker.scan(surface, picker.earProjection(surface, center), true);
            }
        }
        if (!picker.allowed || picker.hit == null) return null;
        String part = picker.hit.surface().part();
        return !part.isEmpty() && (stroke == null || stroke.equals(part)) ? picker.hit : null;
    }

    // 只用于排除整块不相交的表面。保留实际三角面顺序、投影遮挡和命中点插值。
    private boolean intersectsBounds(Vec3[] corners) {
        Vec3 first = corners[0];
        double minX = first.x, maxX = first.x;
        double minY = first.y, maxY = first.y;
        double minZ = first.z, maxZ = first.z;
        for (int i = 1; i < 8; i++) {
            Vec3 point = corners[i];
            minX = Math.min(minX, point.x);
            maxX = Math.max(maxX, point.x);
            minY = Math.min(minY, point.y);
            maxY = Math.max(maxY, point.y);
            minZ = Math.min(minZ, point.z);
            maxZ = Math.max(maxZ, point.z);
        }
        // 略微外扩，避免薄片、切线和远离原点时的舍入误差漏选。
        double pad = 1e-7;
        return Intersectiond.testRayAab(origin.x, origin.y, origin.z, direction.x, direction.y, direction.z,
                minX - pad, minY - pad, minZ - pad, maxX + pad, maxY + pad, maxZ + pad);
    }

    private void scan(Surface surface, Vec3[] corners, boolean projected) {
        if (!intersectsBounds(corners)) return;
        for (int index = 0; index < FACES.length; index++) {
            int[] face = FACES[index];
            for (int i = 1; i <= 2; i++) {
                int a = face[0], b = face[i], c = face[i + 1];
                Vec3 start = corners[a];
                Vec3 end = corners[b];
                Vec3 third = corners[c];
                edge1.set(end.x - start.x, end.y - start.y, end.z - start.z);
                edge2.set(third.x - start.x, third.y - start.y, third.z - start.z);
                cross.set(direction.x, direction.y, direction.z).cross(edge2);
                double det = edge1.dot(cross);
                if (Math.abs(det) < 1e-9) continue;
                offset.set(origin.x - start.x, origin.y - start.y, origin.z - start.z);
                double u = offset.dot(cross) / det;
                if (u < 0 || u > 1) continue;
                offset.cross(edge1);
                double v = offset.dot(direction.x, direction.y, direction.z) / det;
                if (v < 0 || u + v > 1) continue;
                double distance = edge2.dot(offset) / det;
                if (!Double.isFinite(distance) || distance < 0 || distance >= nearest) continue;

                Vec3[] real = surface.corners();
                Vec3 point = projected ? real[a].scale(1 - u - v).add(real[b].scale(u)).add(real[c].scale(v))
                        : origin.add(direction.scale(distance));
                if (projected && !visible.test(point)) continue;
                Vec3 normal = real[b].subtract(real[a]).cross(real[c].subtract(real[a])).normalize();
                if (normal.dot(direction) > 0) normal = normal.scale(-1);
                nearest = distance;
                hit = new Hit(surface, point, normal, a, b, c, (float) u, (float) v);
                allowed = index == TOP || !surface.part().startsWith("scalp/");
            }
        }
    }

    private Vec3[] earProjection(Surface surface, Vec3 center) {
        Vec3 view = center.subtract(origin).normalize();
        Vec3[] points = new Vec3[8];
        for (int i = 0; i < points.length; i++) {
            Vec3 source = surface.corners()[i];
            Vec3 delta = source.subtract(center);
            Vec3 plane = delta.subtract(view.scale(delta.dot(view)));
            points[i] = source.add(plane.scale(GroomingClient.EAR_HIT_RADIUS_SCALE - 1));
        }
        return points;
    }

    static Map<String, Vec3> earCenters(List<Surface> surfaces) {
        // 每只耳朵分别累计坐标和顶点数，第四个分量用于计数。
        Map<String, Vector4d> groups = new HashMap<>();
        for (var surface : surfaces) {
            if (!surface.part().startsWith("ear/")) continue;
            var sum = groups.computeIfAbsent(surface.part(), key -> new Vector4d(0.0));
            for (var point : surface.corners()) sum.add(point.x, point.y, point.z, 1.0);
        }
        if (groups.isEmpty()) return Map.of();
        Map<String, Vec3> centers = new HashMap<>();
        groups.forEach((part, sum) -> centers.put(part, new Vec3(sum.x, sum.y, sum.z).scale(1.0 / sum.w)));
        return centers;
    }
}
