package com.github.JumDa5he.moreanimation.sleepblanket;

import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.List;

import static com.github.JumDa5he.moreanimation.sleepblanket.BlanketSurface.Mesh;

/** 身体高度场留在床上。只有材质点沿床移动，落在何处就从何处重新取支撑。 */
final class BlanketDrape {
    private Mesh source, visible;
    private BlanketDrawMesh draw, buffer;
    private BlanketMotion.Frame last;
    private Vec3[] points, normals;
    private double[] nx, ny, nz, contact;
    private BlanketCanopy canopy;

    Mesh update(Mesh base, BlanketMotion.Frame frame) {
        return update(base, frame, null);
    }

    Mesh update(Mesh base, BlanketMotion.Frame frame, BlanketSupport.Frame body) {
        // 收手时只变手臂权重，布料已经静止，保留之前的网格与顶点。
        if (frame.flat()) frame = BlanketMotion.Frame.FLAT;
        if (base == source && frame.equals(last)) return visible;
        if (base != source) canopy = null;
        if ((frame.hood() || frame.tuck().inside()) && canopy == null) canopy = new BlanketCanopy(base, body);
        source = base;
        last = frame;
        visible = frame == BlanketMotion.Frame.FLAT ? base : move(base, frame);
        draw = null;
        return visible;
    }

    boolean coversHead() {
        return last != null && last.hood();
    }

    BlanketDrawMesh draw() {
        if (visible == null) return null;
        if (draw == null) draw = buffer = BlanketDrawMesh.bake(visible, source, buffer);
        return draw;
    }

    private Mesh move(Mesh base, BlanketMotion.Frame frame) {
        int count = base.points().length;
        if (points == null || points.length != count) {
            points = new Vec3[count];
            normals = new Vec3[count];
            nx = new double[count];
            ny = new double[count];
            nz = new double[count];
            contact = new double[count];
        }
        for (int column = 0; column <= base.columns(); column++) moveColumn(base, frame, column);
        BlanketSurface.normals(base.columns(), base.rows(), base.cells(), points, normals, nx, ny, nz);
        return new Mesh(base.columns(), base.rows(), points, normals, base.cells(), base.opening(), base.xMin(),
                base.zMin(), base.step(), base.tick(), base.tailParts(), contact);
    }

    private void moveColumn(Mesh base, BlanketMotion.Frame frame, int column) {
        Vec3[] rest = base.points();
        int stride = base.columns() + 1, end = base.index(column, base.rows());
        int first = column;
        while (first < end - stride && rest[first + stride].z <= rest[first].z + 1e-7) first += stride;
        double x = rest[first].x, startZ = rest[first].z, length = rest[end].z - startZ;
        if (length < 1e-5) {
            for (int k = column; k <= end; k += stride) {
                points[k] = rest[k];
                contact[k] = rest[k].y;
            }
            return;
        }
        double right = BlanketFold.ease(.5 + x / .88);
        double head = frame.headL() * (1 - right) + frame.headR() * right;
        double foot = frame.footL() * (1 - right) + frame.footR() * right;
        var tuck = frame.tuck();
        double slide = head < 0 ? Math.max(-1, head * BlanketFold.UNIT / BlanketFold.HOOD) * (startZ - canopy.front)
                : tuck.front(x, head * length, length);
        double front = startZ + slide;
        double span = Math.max(length * .08, length * (1 - foot) - slide);
        double squeeze = Math.max(0, 1 - span / length);
        double dx = x - BlanketFold.x(frame.grip());
        double hand = frame.lift() * Math.exp(-dx * dx / .057);
        double self = tuck.rise(x);
        double under = Math.max(0, slide / length);
        double opened = BlanketFold.ease((Math.max(under, foot) + Math.max(0, -head)) * 5);
        double side = BlanketFold.ease((Math.abs(x) - .44) / .26);
        double over = BlanketFold.ease(-slide / .095);
        // 表、里和封边使用相同材质列。沿床移动后重新查实际身体，不能把原处的鼓包带走。
        int low = first;
        for (int k = column; k <= end; k += stride) {
            double t = Math.max(0, (rest[k].z - startZ) / length);
            double z = front + t * span;
            while (low + stride < end && rest[low + stride].z < z) low += stride;
            Vec3 a = rest[low], b = rest[low + stride];
            double v = Math.max(0, Math.min(1, (z - a.z) / Math.max(1e-7, b.z - a.z)));
            double y = a.y + (b.y - a.y) * v;
            double floor = base.support()[low] + (base.support()[low + stride] - base.support()[low]) * v;
            if (over > 0 && z < startZ + .69) {
                double hood = canopy.sample(column, z);
                double blend = over * (1 - BlanketTuck.curve(z - startZ, .46, .69));
                y += (z < startZ ? hood - y : Math.max(0, hood - y)) * blend;
                floor += (z < startZ ? hood - floor : Math.max(0, hood - floor)) * blend;
            }
            // 被头、脚口和垂边不均匀堆高。把褶皱留在内侧，松手时开口贴着身体或床垫收边。
            double hem = 1 - BlanketFold.ease(Math.min(t, 1 - t) / .17);
            double close = opened * Math.max(hem, side);
            y += (floor - y) * close * .89;
            double outside = Math.max(0, Math.max(Math.abs(x) - .5, Math.max(-z, z - 2)));
            double fall = opened * Math.min(.25, outside * .81) * BlanketFold.ease((.66 - floor) / .18);
            y = Math.max(BlanketFold.MIN_SURFACE_Y, y - fall);
            floor = Math.max(BlanketFold.MIN_SURFACE_Y, floor - fall);
            double folds = pleat(t, x, under, foot, squeeze) * (1 - .90 * close);
            double d = BlanketFold.foot(frame.grip()) ? 1 - t : t;
            double lift = hand * (1 - BlanketFold.ease(d / .53)) + self * (1 - BlanketFold.ease(t / .52));
            lift += tuck.drop() * (1 - .73 * t) + frame.kick().rise(x, z);
            double top = y + folds + lift;
            contact[k] = tuck.inside() ? top : floor + lift;
            if (tuck.inside() && z <= startZ + .65)
                top = Math.max(top, canopy.sleeve(column, z, span / length));
            // 只有低于床沿的自由垂边向床侧收进。每个点的横移小于一格网宽，保留受力处的形状。
            double slack = Math.max(0, Math.abs(x) - .505);
            double inward = opened * Math.min(base.step() * .65, slack * .62)
                    * BlanketFold.ease((BlanketSurface.BED_HEIGHT - top) / .265);
            points[k] = new Vec3(x - Math.copySign(inward, x), top, z);
        }
    }

    private static double pleat(double t, double x, double under, double foot, double squeeze) {
        double pile = under * (.38 + .62 * t) + foot * (1 - .62 * t);
        double ripple = .5 + .5 * Math.cos(t * 8 * Math.PI + x * 2.8 + squeeze * 1.4);
        return pile * (.042 + .103 * ripple) + squeeze * .013;
    }

    /** 选抓点时只预估被沿的一个材质点，使用与整幅布相同的支撑位置和波峰。 */
    static Vec3 predict(Mesh base, int col, double shift) {
        var rest = base.points();
        int stride = base.columns() + 1, end = base.index(col, base.rows()), low = col;
        double start = rest[col].z;
        double length = Math.max(1e-6, rest[end].z - start);
        double z = start + Math.min(length * .73, shift);
        while (low + stride < end && rest[low + stride].z <= z) low += stride;
        var a = rest[low];
        var b = rest[low + stride];
        double y = a.y + (b.y - a.y) * (z - a.z) / Math.max(1e-7, b.z - a.z);
        double squeeze = (z - start) / length;
        double floor = base.support()[low] + (base.support()[low + stride] - base.support()[low]) * (z - a.z)
                / Math.max(1e-7, b.z - a.z);
        double close = BlanketFold.ease(squeeze * 5);
        y += (floor - y) * close * .89;
        return new Vec3(a.x, y + pleat(0, a.x, squeeze, 0, squeeze) * (1 - .90 * close)
                + .014 + BlanketShape.SURFACE_OFFSET, z);
    }

    /** 手臂解算和绘制都取这条实际被沿，跳过颈部裁切留下的零面积行。 */
    static Vec3 edge(Mesh mesh, double x) {
        double col = Math.max(0, Math.min(mesh.columns(), (x - mesh.xMin()) / mesh.step()));
        int left = Math.min(mesh.columns() - 1, (int) col);
        int row = 0;
        while (row + 1 < mesh.rows() && !mesh.cell(left, row)) row++;
        var a = mesh.points()[mesh.index(left, row)];
        var b = mesh.points()[mesh.index(left + 1, row)];
        return a.lerp(b, col - left);
    }

    /** 蒙头后从内侧托住布面，推到领口时掌心跟随被沿，不需要把手伸到枕头外。 */
    static Vec3 under(Mesh mesh, Mesh base, double x, BlanketTuck tuck) {
        double col = Math.max(0, Math.min(mesh.columns(), (x - mesh.xMin()) / mesh.step()));
        int left = Math.min(mesh.columns() - 1, (int) col);
        double z = edge(base, x).z - .24 * (1 - tuck.progress());
        return atZ(mesh, left, z).lerp(atZ(mesh, left + 1, z), col - left);
    }

    /** 从被里推开时，短臂未必够得到枕头上方。沿抓点所在的布列向肩膀找第一个能触及的点。 */
    static Vec3 reachableUnder(Mesh mesh, Vec3 point, Vec3 shoulder, double length, double inset) {
        double radius = length * .985;
        double dx = point.x - shoulder.x;
        double limit = radius * radius - dx * dx;
        double y = shoulder.y - inset;
        double ay = point.y - y, az = point.z - shoulder.z;
        double best = ay * ay + az * az;
        if (best <= limit || az >= radius) return point;

        // 抓点沿脸颊滑动时在相邻布列间插值。直接求布边与活动范围的交点，不重复试算骨骼。
        double col = Math.max(0, Math.min(mesh.columns(), (point.x - mesh.xMin()) / mesh.step()));
        int left = Math.min(mesh.columns() - 1, (int) col);
        double f = col - left, by = ay, bz = az;
        for (int k = left; k < mesh.points().length; k += mesh.columns() + 1) {
            double ny = mesh.support()[k] * (1 - f) + mesh.support()[k + 1] * f - y;
            double nz = mesh.points()[k].z * (1 - f) + mesh.points()[k + 1].z * f - shoulder.z;
            if (nz <= az + 1e-9) continue;
            double dy = ny - ay, dz = nz - az;
            double square = dy * dy + dz * dz;
            double dot = -(ay * dy + az * dz);
            double at = Math.min(1, Math.max(0, dot / square));
            double cy = ay + at * dy, cz = az + at * dz;
            double error = cy * cy + cz * cz;
            if (error <= limit) {
                double disc = dot * dot - square * (ay * ay + az * az - limit);
                double t = Math.max(0, Math.min(at, (dot - Math.sqrt(Math.max(0, disc))) / square));
                return new Vec3(point.x, y + ay + t * dy, shoulder.z + az + t * dz);
            }
            if (error < best) {
                best = error;
                by = cy;
                bz = cz;
            }
            if (nz >= radius) break;
            ay = ny;
            az = nz;
        }
        return new Vec3(point.x, y + by, shoulder.z + bz);
    }

    private static Vec3 atZ(Mesh mesh, int col, double z) {
        int stride = mesh.columns() + 1;
        int end = mesh.index(col, mesh.rows()), low = col;
        while (low + stride < end && mesh.points()[low + stride].z < z) low += stride;
        var a = mesh.points()[low];
        var b = mesh.points()[low + stride];
        double t = Math.max(0, Math.min(1, (z - a.z) / Math.max(1e-7, b.z - a.z)));
        // 用没有被袖子抬高的内层计算目标，外层仍能裹住袖子。
        double y = mesh.support()[low] + (mesh.support()[low + stride] - mesh.support()[low]) * t;
        return new Vec3(a.x, y, a.z + (b.z - a.z) * t);
    }

    /** 没有读到模型时仍可掀被。使用原来的床宽、隆起曲线和垂边，内外层共用同一网格。 */
    static Mesh fixed() {
        int columns = 24, rows = 26, count = (columns + 1) * (rows + 1);
        double start = BlanketShape.HEAD_OPENING_LENGTH;
        var points = new Vec3[count];
        var normals = new Vec3[count];
        var cells = new boolean[columns * rows];
        Arrays.fill(cells, true);
        for (int i = 0; i <= columns; i++) {
            double x = (i - columns / 2) * .05;
            double u = Math.max(-.5, Math.min(.5, x / BlanketShape.WIDTH));
            int c = 0;
            float[] cross = BlanketShape.CROSS_X;
            while (c + 2 < cross.length && u > cross[c + 1]) c++;
            double mix = (u - cross[c]) / (cross[c + 1] - cross[c]);
            for (int j = 0; j <= rows; j++) {
                double z = start + j * .05;
                float t = (float) Math.min(1, (z - start) / BlanketShape.LENGTH);
                double height = BlanketShape.topHeight(c, t) * (1 - mix) + BlanketShape.topHeight(c + 1, t) * mix;
                double drop = Math.max((Math.abs(x) - .52) / .08, (z - start - BlanketShape.LENGTH) / .15);
                double y = height + Math.max(0, Math.min(1, drop)) * (BlanketShape.hemHeight(t) - height);
                points[j * (columns + 1) + i] = new Vec3(x, y, z);
            }
        }
        BlanketSurface.normals(columns, rows, cells, points, normals, new double[count], new double[count], new double[count]);
        var opening = new BlanketSurface.Opening(0, .5, .23, .29, start, List.of());
        var floor = new double[count];
        for (int i = 0; i < count; i++) floor[i] = points[i].y;
        return new Mesh(columns, rows, points, normals, cells, opening, -.6, start, .05, 0, 0, floor);
    }
}
