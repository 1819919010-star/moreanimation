package com.github.JumDa5he.moreanimation.sleepblanket;

import net.minecraft.world.phys.Vec3;

/** 仅在按下时检测可见三角形，用原始布料行号区分被头和被尾，掀过中线仍能拉回。 */
final class BlanketPick {
    record Hit(Vec3 point, double distance, int grip, double length) {
        /** 在最初命中的高度拖动。接近平视时改用抓取深度，避免一按就跳到远处。 */
        double travel(Vec3 eye, Vec3 direction) {
            double dy = point.y - eye.y;
            double weight = BlanketFold.ease((Math.abs(dy) / Math.max(1e-5, distance) - .035) / .12);
            double along = direction.y * Math.copySign(1, dy);
            double projected = Math.min(Math.max(6, distance), Math.abs(dy) / Math.max(.035, along));
            double depth = distance + weight * (projected - distance);
            double delta = eye.z + direction.z * depth - point.z;
            return (BlanketFold.foot(grip) ? -delta : delta) / length;
        }
    }

    private BlanketPick() {}

    static Hit find(BlanketSurface.Mesh mesh, Vec3 eye, Vec3 direction, double reach) {
        int stride = mesh.columns() + 1;
        Vec3[] p = mesh.points();
        Vec3 origin = eye.add(0, -BlanketShape.SURFACE_OFFSET, 0);
        int cell = -1;
        double best = reach;
        for (int row = 0; row < mesh.rows(); row++) {
            for (int x = 0; x < mesh.columns(); x++) {
                if (!mesh.cell(x, row)) continue;
                int k = mesh.index(x, row);
                double t = Math.min(triangle(origin, direction, p[k], p[k + stride], p[k + stride + 1]),
                        triangle(origin, direction, p[k], p[k + stride + 1], p[k + 1]));
                if (t < best) {
                    best = t;
                    cell = k;
                }
            }
        }
        if (cell < 0) return null;
        int column = cell % stride, start = 0, end = mesh.rows();
        while (start < end && !mesh.cell(column, start)) start++;
        while (end > start && !mesh.cell(column, end - 1)) end--;
        var point = eye.add(direction.scale(best));
        boolean foot = (cell / stride - start + .5) * 2 >= end - start;
        return new Hit(point, best, BlanketFold.grip(point.x, foot), Math.max(.45, (end - start) * mesh.step()));
    }

    private static double triangle(Vec3 origin, Vec3 dir, Vec3 a, Vec3 b, Vec3 c) {
        double ux = b.x - a.x, uy = b.y - a.y, uz = b.z - a.z;
        double vx = c.x - a.x, vy = c.y - a.y, vz = c.z - a.z;
        double px = dir.y * vz - dir.z * vy, py = dir.z * vx - dir.x * vz, pz = dir.x * vy - dir.y * vx;
        double det = ux * px + uy * py + uz * pz;
        if (Math.abs(det) < 1e-10) return Double.POSITIVE_INFINITY;
        double x = origin.x - a.x, y = origin.y - a.y, z = origin.z - a.z;
        double u = (x * px + y * py + z * pz) / det;
        if (u < -1e-7 || u > 1.0000001) return Double.POSITIVE_INFINITY;
        double qx = y * uz - z * uy, qy = z * ux - x * uz, qz = x * uy - y * ux;
        double v = (dir.x * qx + dir.y * qy + dir.z * qz) / det;
        if (v < -1e-7 || v + u > 1.0000001) return Double.POSITIVE_INFINITY;
        double t = (vx * qx + vy * qy + vz * qz) / det;
        return t > 0 ? t : Double.POSITIVE_INFINITY;
    }
}
