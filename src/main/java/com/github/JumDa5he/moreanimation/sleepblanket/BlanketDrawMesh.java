package com.github.JumDa5he.moreanimation.sleepblanket;

/**
 * 仅在被面改变时展开顶点；每帧绘制不再构造向量、索引数组或下层几何。
 */
public record BlanketDrawMesh(float[] vertices) {
    public static BlanketDrawMesh bake(BlanketSurface.Mesh mesh) {
        return bake(mesh, mesh, null);
    }

    /** 位置和法线取当前布面，纹理使用未形变的布料坐标。 */
    static BlanketDrawMesh bake(BlanketSurface.Mesh mesh, BlanketSurface.Mesh material, BlanketDrawMesh reuse) {
        int quads = 0;
        for (int z = 0; z < mesh.rows(); z++)
            for (int x = 0; x < mesh.columns(); x++)
                if (mesh.cell(x, z)) {
                    quads += 2;
                    if (!mesh.cell(x - 1, z)) quads++;
                    if (!mesh.cell(x + 1, z)) quads++;
                    if (!mesh.cell(x, z - 1)) quads++;
                    if (!mesh.cell(x, z + 1)) quads++;
                }
        int size = quads * 4 * 8;
        var output = reuse != null && reuse.vertices.length == size ? reuse : new BlanketDrawMesh(new float[size]);
        float[] data = output.vertices;
        int offset = 0;
        for (int z = 0; z < mesh.rows(); z++)
            for (int x = 0; x < mesh.columns(); x++)
                if (mesh.cell(x, z)) {
                    int a = mesh.index(x, z), b = mesh.index(x, z + 1), c = mesh.index(x + 1, z + 1), d = mesh.index(x + 1, z);
                    double tx = Math.floor((material.points()[a].x + material.points()[c].x) * .5 + 1e-8);
                    double tz = Math.floor((material.points()[a].z + material.points()[c].z) * .5 + 1e-8);
                    offset = surface(data, offset, mesh, material, a, tx, tz, false);
                    offset = surface(data, offset, mesh, material, b, tx, tz, false);
                    offset = surface(data, offset, mesh, material, c, tx, tz, false);
                    offset = surface(data, offset, mesh, material, d, tx, tz, false);
                    // 内外层共用对角线，避免急弯处底面三角形穿出表面。
                    offset = surface(data, offset, mesh, material, a, tx, tz, true);
                    offset = surface(data, offset, mesh, material, d, tx, tz, true);
                    offset = surface(data, offset, mesh, material, c, tx, tz, true);
                    offset = surface(data, offset, mesh, material, b, tx, tz, true);
                    if (!mesh.cell(x - 1, z)) offset = rim(data, offset, mesh, material, b, a);
                    if (!mesh.cell(x + 1, z)) offset = rim(data, offset, mesh, material, d, c);
                    if (!mesh.cell(x, z - 1)) offset = rim(data, offset, mesh, material, a, d);
                    if (!mesh.cell(x, z + 1)) offset = rim(data, offset, mesh, material, c, b);
                }
        return output;
    }

    private static int surface(float[] out, int k, BlanketSurface.Mesh mesh, BlanketSurface.Mesh material,
                               int id, double tx, double tz, boolean bottom) {
        var uv = material.points()[id];
        var p = mesh.points()[id];
        var n = mesh.normals()[id];
        double t = bottom ? innerDrop(n.y) : 0, s = bottom ? -1 : 1;
        return put(out, k, p.x, p.y - t, p.z, n.x * s, n.y * s, n.z * s,
                Math.max(0, Math.min(16, (uv.x - tx) * 16)), Math.max(0, Math.min(16, (uv.z - tz) * 16)));
    }

    // 沿床面竖直方向收进内衬，坡面适当补厚，最大值仍小于身体留隙。
    private static double innerDrop(double normalY) {
        return BlanketSurface.THICKNESS / Math.max(.65, normalY);
    }

    private static int rim(float[] out, int k, BlanketSurface.Mesh mesh, BlanketSurface.Mesh material, int ai, int bi) {
        var a = mesh.points()[ai];
        var b = mesh.points()[bi];
        double nx = a.z - b.z, nz = b.x - a.x;
        double length = Math.sqrt(nx * nx + nz * nz);
        if (length > 1e-10) {
            nx /= length;
            nz /= length;
        } else {
            nx = 1;
            nz = 0;
        }
        double u = Math.min(16, material.points()[ai].distanceTo(material.points()[bi]) * 16);
        k = put(out, k, a.x, a.y, a.z, nx, 0, nz, 0, 0);
        k = put(out, k, a.x, a.y - innerDrop(mesh.normals()[ai].y), a.z, nx, 0, nz, 0, 1);
        k = put(out, k, b.x, b.y - innerDrop(mesh.normals()[bi].y), b.z, nx, 0, nz, u, 1);
        return put(out, k, b.x, b.y, b.z, nx, 0, nz, u, 0);
    }

    private static int put(float[] out, int k, double x, double y, double z, double nx, double ny, double nz, double u, double v) {
        out[k++] = (float) x;
        out[k++] = (float) y;
        out[k++] = (float) z;
        out[k++] = (float) nx;
        out[k++] = (float) ny;
        out[k++] = (float) nz;
        out[k++] = (float) u;
        out[k++] = (float) v;
        return k;
    }
}
