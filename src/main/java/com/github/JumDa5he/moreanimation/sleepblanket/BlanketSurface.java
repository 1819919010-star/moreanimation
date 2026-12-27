package com.github.JumDa5he.moreanimation.sleepblanket;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 床局部空间的有界高度场：保守支撑不被平滑削低，空处向床面或下摆回落。
 */
public final class BlanketSurface {
    public static final double CELL = 1.0 / 12, CLEARANCE = .045, MARGIN = .25, BED_HEIGHT = .575;
    public static final int MAX_CELLS = 64, RELAX_PASSES = 12;
    public static final double THICKNESS = .025;
    public static final double NECK_MARGIN = .055, NECK_WAVE = .008;
    private static final int[][] FACES = {{0, 2, 3, 1}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 6, 7, 3}, {0, 4, 6, 2}, {1, 3, 7, 5}};

    public record Opening(double x, double z, double rx, double rz, double neckEdge, List<Vec3> outline) {
        public double edge(double at, double minimum) {
            // 上缘整体停在真实头部靠身体侧的边缘稍下方，不以床上固定位置推到胸口。
            // 全幅截止仍保留，轻微波浪的最低处也在头部之外，不恢复脸孔式缺口。
            return Math.max(minimum, neckEdge + NECK_WAVE * Math.cos((at - x) * 8));
        }
    }

    public record Mesh(int columns, int rows, Vec3[] points, Vec3[] normals, boolean[] cells,
                       Opening opening, double xMin, double zMin, double step, long tick, int tailParts, double[] support) {
        public int index(int x, int z) {
            return z * (columns + 1) + x;
        }

        public boolean cell(int x, int z) {
            return x >= 0 && z >= 0 && x < columns && z < rows && cells[z * columns + x];
        }
    }

    public static Mesh build(BlanketSupport.Frame frame, Mesh previous) {
        var head = new ArrayList<Vec3>();
        var support = new ArrayList<BlanketSupport.Part>();
        int tails = 0;
        for (var part : frame.parts()) {
            if (part.role() == BlanketSupport.Role.HEAD) head.addAll(part.corners());
            else if (part.role() != BlanketSupport.Role.IGNORE && part.role() != BlanketSupport.Role.HEAD_DETAIL
                    && part.role() != BlanketSupport.Role.SLEEVE) {
                support.add(part);
                if (part.role() == BlanketSupport.Role.TAIL) tails++;
            }
        }
        if (head.isEmpty() || support.isEmpty()) return null;
        double hx0 = Double.POSITIVE_INFINITY, hx1 = -hx0, hz0 = hx0, hz1 = -hx0;
        for (var p : head) {
            hx0 = Math.min(hx0, p.x);
            hx1 = Math.max(hx1, p.x);
            hz0 = Math.min(hz0, p.z);
            hz1 = Math.max(hz1, p.z);
        }
        // 只使用实际头部主体定位被子上缘，不让长发和尾巴把被子延伸到脸部。
        var opening = new Opening((hx0 + hx1) * .5, (hz0 + hz1) * .5, Math.max(.15, (hx1 - hx0) * .5 + .035), Math.max(.15, (hz1 - hz0) * .5 + .045), hz1 + NECK_MARGIN, outline(head));
        if (opening.rx > 1.1 || opening.rz > 1.1) return null;
        double x0 = -.5, x1 = .5, z0 = .05, z1 = 2.0;
        for (var part : support)
            for (var p : part.corners()) {
                x0 = Math.min(x0, p.x);
                x1 = Math.max(x1, p.x);
                z0 = Math.min(z0, p.z);
                z1 = Math.max(z1, p.z);
            }
        x0 -= MARGIN;
        x1 += MARGIN;
        z0 = Math.max(z0 - MARGIN, opening.neckEdge - NECK_WAVE);
        z1 += MARGIN;
        if (x1 - x0 > 7 || z1 - z0 > 8) return null;
        double step = CELL;
        while ((x1 - x0) / step > MAX_CELLS - 2 || (z1 - z0) / step > MAX_CELLS - 2) step *= 2;
        x0 = Math.floor(x0 / step) * step;
        z0 = Math.floor(z0 / step) * step;
        x1 = Math.ceil(x1 / step) * step;
        z1 = Math.ceil(z1 / step) * step;
        // 本次床位内只扩不缩，避免轻微摆尾使网格边界及纹理跳动。
        if (previous != null) {
            x0 = Math.min(x0, previous.xMin);
            z0 = Math.min(z0, previous.zMin);
            x1 = Math.max(x1, previous.xMin + previous.columns * previous.step);
            z1 = Math.max(z1, previous.zMin + previous.rows * previous.step);
        }
        while ((x1 - x0) / step > MAX_CELLS - 2 || (z1 - z0) / step > MAX_CELLS - 2) step *= 2;
        x0 = Math.floor(x0 / step) * step;
        z0 = Math.floor(z0 / step) * step;
        x1 = Math.ceil(x1 / step) * step;
        z1 = Math.ceil(z1 / step) * step;
        int nx = (int) Math.round((x1 - x0) / step), nz = (int) Math.round((z1 - z0) / step);
        if (nx > MAX_CELLS || nz > MAX_CELLS || nx < 2 || nz < 2) return null;
        int count = (nx + 1) * (nz + 1);
        double[] floor = new double[count], height = new double[count], resting = new double[count];
        Vec3[] points = new Vec3[count];
        boolean[] supported = new boolean[nx * nz];
        double[] neck = new double[nx + 1];
        for (int x = 0; x <= nx; x++) neck[x] = opening.edge(x0 + x * step, z0);
        for (int z = 0; z <= nz; z++)
            for (int x = 0; x <= nx; x++) {
                int k = z * (nx + 1) + x;
                double px = x0 + x * step, pz = Math.max(z0 + z * step, neck[x]);
                points[k] = new Vec3(px, 0, pz);
                floor[k] = resting[k] = rest(px, pz);
            }
        var polygon = new ClipWork();
        for (var part : support) support(part, points, floor, supported, nx, nz, x0, z0, step, polygon);
        System.arraycopy(floor, 0, height, 0, count);
        // 仅在局部传播撑起高度，空处有持续向休止面回落的偏置。
        double[] next = new double[count];
        for (int pass = 0; pass < RELAX_PASSES; pass++) {
            for (int z = 0; z <= nz; z++)
                for (int x = 0; x <= nx; x++) {
                    int k = z * (nx + 1) + x;
                    double sum = 0;
                    int n = 0;
                    if (x > 0) {
                        sum += height[k - 1];
                        n++;
                    }
                    if (x < nx) {
                        sum += height[k + 1];
                        n++;
                    }
                    if (z > 0) {
                        sum += height[k - nx - 1];
                        n++;
                    }
                    if (z < nz) {
                        sum += height[k + nx + 1];
                        n++;
                    }
                    next[k] = Math.max(floor[k], (sum + .22 * resting[k]) / (n + .22));
                }
            double[] old = height;
            height = next;
            next = old;
        }
        boolean[] cells = new boolean[nx * nz];
        // 被面外轮廓由各行支撑与床沿决定，去掉巨大矩形的空角，不按九根尾巴切成九条布。
        int[] left = new int[nz], right = new int[nz];
        Arrays.fill(left, nx);
        Arrays.fill(right, -1);
        for (int z = 0; z < nz; z++)
            for (int x = 0; x < nx; x++) {
                var a = points[z * (nx + 1) + x];
                var b = points[(z + 1) * (nx + 1) + x + 1];
                boolean bed = a.x <= .58 && b.x >= -.58 && a.z <= 2.08 && b.z >= 0;
                if (supported[z * nx + x] || bed) {
                    left[z] = Math.min(left[z], x);
                    right[z] = Math.max(right[z], x);
                }
            }
        int radius = (int) Math.ceil(MARGIN / step);
        for (int z = 0; z < nz; z++) {
            int l = nx, r = -1;
            for (int j = Math.max(0, z - radius); j <= Math.min(nz - 1, z + radius); j++)
                if (right[j] >= 0) {
                    int spread = Math.max(1, (int) Math.ceil(Math.sqrt(Math.max(0, radius * radius - (j - z) * (j - z)))));
                    l = Math.min(l, left[j] - spread);
                    r = Math.max(r, right[j] + spread);
                }
            for (int x = Math.max(0, l); x <= Math.min(nx - 1, r); x++) {
                int k = z * (nx + 1) + x;
                if (points[k + nx + 1].z - points[k].z > 1e-5 || points[k + nx + 2].z - points[k + 1].z > 1e-5)
                    cells[z * nx + x] = true;
            }
        }
        double lowering = previous == null ? 1 : 1 - Math.exp(-Math.max(1, frame.tick() - previous.tick) / 5.0);
        for (int z = 0; z <= nz; z++)
            for (int x = 0; x <= nx; x++) {
                int k = z * (nx + 1) + x;
                var p = points[k];
                double free = Math.min(1, Math.max(0, (height[k] - floor[k]) / .12));
                double fold = .012 * Math.sin(p.z * 18 + p.x * 3) * free;
                double y = Math.max(floor[k], height[k] + fold);
                if (previous != null && previous.step == step) {
                    int ox = (int) Math.round((p.x - previous.xMin) / step), oz = (int) Math.round((z0 + z * step - previous.zMin) / step);
                    if (ox >= 0 && ox <= previous.columns && oz >= 0 && oz <= previous.rows) {
                        var old = previous.points[previous.index(ox, oz)];
                        if (Math.abs(old.z - p.z) < .025 && old.y > y) y = y + (old.y - y) * (1 - lowering);
                    }
                }
                points[k] = new Vec3(p.x, y, p.z);
            }
        Vec3[] normals = new Vec3[count];
        normals(nx, nz, cells, points, normals, new double[count], new double[count], new double[count]);
        return new Mesh(nx, nz, points, normals, cells, opening, x0, z0, step, frame.tick(), tails, floor);
    }

    static void normals(int nx, int nz, boolean[] cells, Vec3[] points, Vec3[] normals,
                        double[] normalX, double[] normalY, double[] normalZ) {
        int count = points.length;
        Arrays.fill(normalX, 0);
        Arrays.fill(normalY, 0);
        Arrays.fill(normalZ, 0);
        for (int z = 0; z < nz; z++)
            for (int x = 0; x < nx; x++)
                if (cells[z * nx + x]) {
                    int a = z * (nx + 1) + x, b = a + nx + 1, c = b + 1, d = a + 1;
                    addNormal(points, normalX, normalY, normalZ, a, b, c);
                    addNormal(points, normalX, normalY, normalZ, a, c, d);
                }
        for (int k = 0; k < count; k++) {
            var normal = new Vec3(normalX[k], normalY[k], normalZ[k]);
            normals[k] = normal.lengthSqr() > 1e-10 ? normal.normalize() : new Vec3(0, 1, 0);
        }
    }

    private static List<Vec3> outline(List<Vec3> points) {
        var sorted = new ArrayList<>(points);
        sorted.sort(Comparator.comparingDouble((Vec3 p) -> p.x).thenComparingDouble(p -> p.z));
        var hull = new ArrayList<Vec3>();
        for (var p : sorted) {
            while (hull.size() > 1 && cross(hull.get(hull.size() - 2), hull.get(hull.size() - 1), p) <= 1e-10)
                hull.remove(hull.size() - 1);
            hull.add(p);
        }
        int lower = hull.size();
        for (int i = sorted.size() - 2; i >= 0; i--) {
            var p = sorted.get(i);
            while (hull.size() > lower && cross(hull.get(hull.size() - 2), hull.get(hull.size() - 1), p) <= 1e-10)
                hull.remove(hull.size() - 1);
            hull.add(p);
        }
        if (hull.size() > 1) hull.remove(hull.size() - 1);
        return List.copyOf(hull);
    }

    private static double cross(Vec3 a, Vec3 b, Vec3 c) {
        return (b.x - a.x) * (c.z - a.z) - (b.z - a.z) * (c.x - a.x);
    }

    static double rest(double x, double z) {
        double outside = Math.hypot(Math.max(0, Math.abs(x) - .5), Math.max(0, Math.max(-z, z - 2)));
        return Math.max(.18, BED_HEIGHT - outside * 1.05);
    }

    private static void addNormal(Vec3[] p, double[] nx, double[] ny, double[] nz, int a, int b, int c) {
        double bx = p[b].x - p[a].x, by = p[b].y - p[a].y, bz = p[b].z - p[a].z;
        double cx = p[c].x - p[a].x, cy = p[c].y - p[a].y, cz = p[c].z - p[a].z;
        double x = by * cz - bz * cy, y = bz * cx - bx * cz, z = bx * cy - by * cx;
        if (x * x + y * y + z * z < 1e-14) return;
        nx[a] += x;
        ny[a] += y;
        nz[a] += z;
        nx[b] += x;
        ny[b] += y;
        nz[b] += z;
        nx[c] += x;
        ny[c] += y;
        nz[c] += z;
    }

    /** 被身和蒙头部分按同一套三角面裁切。仅被身需要记录支撑范围来确定两侧下摆。 */
    static void support(BlanketSupport.Part part, Vec3[] points, double[] height, boolean[] supported,
                        int columns, int rows, double x, double z, double cell, ClipWork polygon) {
        var corners = part.corners();
        for (var face : FACES) {
            raster(corners.get(face[0]), corners.get(face[1]), corners.get(face[2]), points, height, supported,
                    columns, rows, x, z, cell, polygon);
            raster(corners.get(face[0]), corners.get(face[2]), corners.get(face[3]), points, height, supported,
                    columns, rows, x, z, cell, polygon);
        }
    }

    private static void raster(Vec3 a, Vec3 b, Vec3 c, Vec3[] p, double[] floor, boolean[] supported,
                               int nx, int nz, double x0, double z0, double step, ClipWork polygon) {
        double area = (b.x - a.x) * (c.z - a.z) - (b.z - a.z) * (c.x - a.x);
        if (Math.abs(area) < 1e-10) return;
        double minX = Math.min(a.x, Math.min(b.x, c.x)), maxX = Math.max(a.x, Math.max(b.x, c.x));
        double minZ = Math.min(a.z, Math.min(b.z, c.z)), maxZ = Math.max(a.z, Math.max(b.z, c.z));
        int fromX = Math.max(0, (int) Math.floor((minX - x0) / step)), toX = Math.min(nx - 1, (int) Math.floor((maxX - x0) / step));
        int fromZ = Math.max(0, (int) Math.floor((minZ - z0) / step) - 1), toZ = Math.min(nz - 1, (int) Math.floor((maxZ - z0) / step));
        for (int x = fromX; x <= toX; x++)
            for (int z = minZ <= Math.max(p[x].z, p[x + 1].z) + step ? 0 : fromZ; z <= toZ; z++) {
                int k = z * (nx + 1) + x;
                double low = Math.min(p[k].z, p[k + 1].z), high = Math.max(p[k + nx + 1].z, p[k + nx + 2].z);
                if (high - low < 1e-6 || high < minZ || low > maxZ) continue;
                polygon.reset(a, b, c);
                polygon.axis(p[k].x, true, true);
                polygon.axis(p[k + 1].x, true, false);
                polygon.axis(low, false, true);
                polygon.axis(high, false, false);
                if (Math.abs(p[k].z - p[k + 1].z) > 1e-7 || Math.abs(p[k + nx + 1].z - p[k + nx + 2].z) > 1e-7) {
                    polygon.edge(p[k], p[k + 1]);
                    polygon.edge(p[k + 1], p[k + nx + 2]);
                    polygon.edge(p[k + nx + 2], p[k + nx + 1]);
                    polygon.edge(p[k + nx + 1], p[k]);
                }
                if (polygon.count == 0) continue;
                double h = -Double.MAX_VALUE;
                for (int i = 1; i < polygon.count * 3; i += 3) h = Math.max(h, polygon.input[i]);
                h += CLEARANCE;
                floor[k] = Math.max(floor[k], h);
                floor[k + 1] = Math.max(floor[k + 1], h);
                floor[k + nx + 1] = Math.max(floor[k + nx + 1], h);
                floor[k + nx + 2] = Math.max(floor[k + nx + 2], h);
                if (supported != null) supported[z * nx + x] = true;
            }
    }

    /**
     * 三角形最多依次裁剪八条边，凸多边形最多十一点；双缓冲覆盖整次网格构建。
     */
    static final class ClipWork {
        double[] input = new double[48], output = new double[48];
        int count;

        void reset(Vec3 a, Vec3 b, Vec3 c) {
            count = 3;
            input[0] = a.x;
            input[1] = a.y;
            input[2] = a.z;
            input[3] = b.x;
            input[4] = b.y;
            input[5] = b.z;
            input[6] = c.x;
            input[7] = c.y;
            input[8] = c.z;
        }

        void axis(double value, boolean xAxis, boolean keepGreater) {
            if (count == 0) return;
            int axis = xAxis ? 0 : 2, last = (count - 1) * 3, written = 0;
            double previous = input[last + axis] - value;
            boolean was = keepGreater ? previous >= -1e-8 : previous <= 1e-8;
            for (int now = 0; now < count * 3; now += 3) {
                double next = input[now + axis] - value;
                boolean in = keepGreater ? next >= -1e-8 : next <= 1e-8;
                if (in != was) written = intersection(last, now, previous / (previous - next), written);
                if (in) {
                    output[written++] = input[now];
                    output[written++] = input[now + 1];
                    output[written++] = input[now + 2];
                }
                last = now;
                previous = next;
                was = in;
            }
            swap(written / 3);
        }

        void edge(Vec3 a, Vec3 b) {
            double dx = b.x - a.x, dz = b.z - a.z;
            if (count == 0 || dx * dx + dz * dz < 1e-14) return;
            int last = (count - 1) * 3, written = 0;
            double previous = dx * (input[last + 2] - a.z) - dz * (input[last] - a.x);
            boolean was = previous >= -1e-8;
            for (int now = 0; now < count * 3; now += 3) {
                double next = dx * (input[now + 2] - a.z) - dz * (input[now] - a.x);
                boolean in = next >= -1e-8;
                if (in != was) written = intersection(last, now, previous / (previous - next), written);
                if (in) {
                    output[written++] = input[now];
                    output[written++] = input[now + 1];
                    output[written++] = input[now + 2];
                }
                last = now;
                previous = next;
                was = in;
            }
            swap(written / 3);
        }

        private int intersection(int last, int now, double t, int written) {
            for (int axis = 0; axis < 3; axis++)
                output[written++] = input[last + axis] + (input[now + axis] - input[last + axis]) * t;
            return written;
        }

        private void swap(int size) {
            double[] saved = input;
            input = output;
            output = saved;
            count = size;
        }
    }

    private BlanketSurface() {
    }
}
