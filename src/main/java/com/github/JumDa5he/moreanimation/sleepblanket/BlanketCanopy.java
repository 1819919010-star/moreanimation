package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.sleepblanket.BlanketSupport.Headboard;
import net.minecraft.world.phys.Vec3;

/** 仅在被头越过领口时采样枕头一侧。耳朵、发饰能顶起被子，但不改变平时领口的位置。 */
final class BlanketCanopy {
    final double front;
    private final int columns, rows;
    private final double step;
    private final double[] height;
    private double[] sleeves;

    BlanketCanopy(BlanketSurface.Mesh base, BlanketSupport.Frame frame) {
        var opening = base.opening();
        columns = base.columns();
        step = base.step();
        double start = Math.min(.036, opening.z() - opening.rz() - .048);
        if (frame != null) {
            for (var part : frame.parts()) {
                if (part.role() != BlanketSupport.Role.HEAD_DETAIL && part.role() != BlanketSupport.Role.HEAD) continue;
                for (var p : part.corners()) start = Math.min(start, p.z - .055);
            }
        }
        front = Math.max(-.32, start);
        rows = Math.max(2, (int) Math.ceil((opening.neckEdge() + .72 - front) / step));
        int stride = columns + 1;
        var points = new Vec3[stride * (rows + 1)];
        var floor = new double[points.length];
        var board = frame == null ? Headboard.PINK : frame.headboard();
        for (int r = 0; r <= rows; r++) for (int c = 0; c <= columns; c++) {
            int k = r * stride + c;
            double x = base.xMin() + c * step, z = front + r * step;
            points[k] = new Vec3(x, 0, z);
            double bed = Math.max(BlanketSurface.rest(x, z), headboard(board, Math.abs(x), z, step));
            // 关闭轮廓时为枕头、耳朵留出固定形状，不能让被面直接穿过头部。
            if (frame == null) {
                double dx = (x - opening.x()) / .56, dz = (z - opening.z()) / .62;
                bed += .84 * Math.sqrt(Math.max(0, 1 - dx * dx - dz * dz));
            }
            floor[k] = bed;
        }
        if (frame != null) {
            var work = new BlanketSurface.ClipWork();
            for (var part : frame.parts()) {
                if (part.role() == BlanketSupport.Role.IGNORE) continue;
                if (part.role() == BlanketSupport.Role.SLEEVE) {
                    if (sleeves == null) sleeves = new double[floor.length];
                    BlanketSurface.support(part, points, sleeves, null, columns, rows, base.xMin(), front, step, work);
                } else {
                    BlanketSurface.support(part, points, floor, null, columns, rows, base.xMin(), front, step, work);
                }
            }
        }
        double[] current = floor.clone(), next = new double[floor.length];
        for (int pass = 0; pass < 8; pass++) {
            for (int r = 0; r <= rows; r++) for (int c = 0; c <= columns; c++) {
                int k = r * stride + c;
                double sum = 0;
                int n = 0;
                if (c > 0) { sum += current[k - 1]; n++; }
                if (c < columns) { sum += current[k + 1]; n++; }
                if (r > 0) { sum += current[k - stride]; n++; }
                if (r < rows) { sum += current[k + stride]; n++; }
                next[k] = Math.max(floor[k], (sum + .26 * floor[k]) / (n + .26));
            }
            var old = current;
            current = next;
            next = old;
        }
        height = current;
    }

    /** 女仆床的床头板高于床垫，蓝床两侧还有立柱。床外无需凭空垫高。 */
    private static double headboard(Headboard board, double x, double z, double cell) {
        if (z < -.11 - cell || z > .23 + cell) return 0;
        if (board == Headboard.BLUE && x > .28 && x < .60 + cell) return 1.05;
        if (x > .50 + cell) return 0;
        if (board == Headboard.PINK) return .835;
        return z < .028 + cell ? 1.005 : .756;
    }

    double sleeve(int column, double z, double stretch) {
        if (sleeves == null) return 0;
        // 蒙头后同一排布会跨过更宽的支撑区。按这排覆盖的宽度取上界，避免袖口落在两排之间。
        double radius = step * Math.min(1.3, .62 * stretch);
        return Math.max(sample(sleeves, column, z), Math.max(sample(sleeves, column, z - radius),
                sample(sleeves, column, z + radius)));
    }

    double sample(int column, double z) {
        return sample(height, column, z);
    }

    private double sample(double[] values, int column, double z) {
        double row = Math.max(0, Math.min(rows, (z - front) / step));
        int r = Math.min(rows - 1, (int) row), i = r * (columns + 1) + column;
        return values[i] + (values[i + columns + 1] - values[i]) * (row - r);
    }
}
