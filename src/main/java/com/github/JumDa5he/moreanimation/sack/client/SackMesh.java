package com.github.JumDa5he.moreanimation.sack.client;

import com.github.JumDa5he.moreanimation.core.ModResources;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 两套封闭袋底的静态网格。布面、折边和绳结共用麻布贴图和同一绘制批次。
 */
final class SackMesh {
    private static final int SIDES = 16;
    private static final RenderType MATERIAL = RenderType.entityCutoutNoCull(
            ModResources.id("textures/entity/maid_sack.png"));
    private static final int CLOTH = 0xffffff, CUFF = 0xe5cfad, ROPE = 0x785735;
    private static final Vertex[] OPEN = build(true), CLOSED = build(false);
    private static final Vertex[] OPEN_HULL = supportPoints(OPEN), CLOSED_HULL = supportPoints(CLOSED);

    private record Vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz,
                          int color, float footWeight) {
    }

    // 高度由袋底向上归一化。布角只在两侧接缝靠地的一小段展开。
    private record Ring(float y, float width, float depth, float squareness, float corner) {
        static Ring round(float y, float radius) {
            return new Ring(y, radius, radius, 0, 0);
        }
    }

    private SackMesh() {
    }

    static void draw(boolean open, PoseStack stack, MultiBufferSource buffers, int light,
                     Vector3f localUp, float width, float height, float depth) {
        var writer = buffers.getBuffer(MATERIAL);
        var pose = stack.last();
        float riseX = localUp.x * width, riseZ = localUp.z * depth;
        float upX = localUp.x / width, upY = localUp.y / height, upZ = localUp.z / depth;
        float verticalHeight = height * localUp.y;
        for (var v : open ? OPEN : CLOSED) {
            // 抵消横截面因袋身倾斜产生的竖直高差，贴地权重从底边向腹部平滑消退。
            float crossRise = riseX * v.x + riseZ * v.z;
            float rise = crossRise * v.footWeight;
            if (v.y < .89f) {
                // 矮坐姿大幅侧倾时，近地一侧仍留有少量层高，避免袋腹压进地面。
                rise = Math.min(rise, crossRise + .90f * verticalHeight * v.y);
            }
            writer.vertex(pose.pose(), v.x - rise * upX, v.y - rise * upY, v.z - rise * upZ)
                    .color(v.color >> 16 & 255, v.color >> 8 & 255, v.color & 255, 255)
                    .uv(v.u, v.v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                    .normal(pose.normal(), v.nx, v.ny, v.nz).endVertex();
        }
    }

    private static Vertex[] build(boolean open) {
        List<Vertex> verts = new ArrayList<>();
        Ring[] body = {
                new Ring(0, 1.25f, 1.12f, .98f, .30f),
                new Ring(.035f, 1.26f, 1.15f, .91f, .24f),
                new Ring(.16f, 1.26f, 1.16f, .77f, .015f),
                new Ring(.39f, 1.33f, 1.23f, .65f, 0),
                new Ring(.60f, 1.31f, 1.21f, .55f, 0),
                new Ring(open ? .74f : .70f, 1.23f, 1.12f, .42f, 0),
                new Ring(open ? .84f : .79f, open ? 1.01f : .95f, .91f, .22f, 0),
                Ring.round(open ? .94f : .89f, open ? .54f : .39f)
        };
        for (int i = 1; i < body.length; i++) strip(verts, body[i - 1], body[i], CLOTH);
        bottom(verts, body[0]);
        if (open) {
            strip(verts, .94f, .54f, 1, .52f, CLOTH);
            strip(verts, .945f, .57f, .99f, .575f, CUFF);
            strip(verts, .99f, .575f, 1, .48f, CUFF);
            strip(verts, 1, .48f, .96f, .44f, CUFF);
            strip(verts, .96f, .44f, .95f, .08f, 0x8f775c);
            cap(verts, .95f, .08f, 0x8f775c);
        } else {
            strip(verts, .89f, .39f, .93f, .21f, CLOTH);
            strip(verts, .93f, .21f, 1, .41f, CLOTH);
            cap(verts, 1, .41f, CUFF);
            strip(verts, .911f, .324f, .926f, .30f, ROPE);
            strip(verts, .925f, .30f, .939f, .278f, ROPE);
            rope(verts, new Vector3f(.02f, .926f, -.28f), new Vector3f(.24f, .951f, -.34f), .031f);
            rope(verts, new Vector3f(.24f, .951f, -.34f), new Vector3f(.13f, .92f, -.38f), .030f);
            rope(verts, new Vector3f(.13f, .92f, -.38f), new Vector3f(-.13f, .949f, -.37f), .031f);
            rope(verts, new Vector3f(-.13f, .949f, -.37f), new Vector3f(.02f, .926f, -.28f), .030f);
            rope(verts, new Vector3f(.07f, .926f, -.36f), new Vector3f(.22f, .851f, -.64f), .029f);
            rope(verts, new Vector3f(.03f, .926f, -.36f), new Vector3f(-.10f, .863f, -.60f), .028f);
        }
        return verts.toArray(Vertex[]::new);
    }

    private static Vector3f point(int i, Ring ring) {
        double a = (i % SIDES) * Math.PI * 2 / SIDES;
        float y = ring.y;
        double c = Math.cos(a), s = Math.sin(a);
        double rimFold = (.025 + y * .033) * Math.cos(5 * a + y) + .025 * Math.sin(3 * a);
        double bodyFold = .023 * Math.cos(3 * a + 1.6 * y) + .015 * Math.sin(5 * a - 2 * y);
        double fold = 1 + rimFold + ring.squareness * (bodyFold - rimFold);
        // 横截面由圆角矩形渐变为圆口。两侧的底角略有长短和前后错位。
        double x = rounded(c, ring.squareness) * ring.width * fold;
        double z = rounded(s, ring.squareness) * ring.depth * fold;
        // 沿侧缝压扁后再向外拉出两个尖角，使前后袋边仍然柔和。
        double seam = Math.pow(Math.abs(c), 8);
        double corner = ring.corner * seam * (c > 0 ? 1.06 : .94);
        x += c * corner;
        z += corner * (.54 * c - .85 * s);
        double ripple = y > .97f ? .008 * Math.cos(5 * a) : 0;
        ripple += ring.squareness * Math.min(y, .02) * (.70 * Math.sin(3 * a + .4) + .30 * Math.cos(2 * a));
        ripple -= Math.min(y * .50, corner * .09);
        return new Vector3f((float) x, (float) (y + ripple), (float) z);
    }

    private static double rounded(double value, float squareness) {
        double edge = Math.copySign(Math.pow(Math.abs(value), .54), value);
        return value + squareness * (edge - value);
    }

    private static void strip(List<Vertex> out, float y0, float r0, float y1, float r1, int color) {
        strip(out, Ring.round(y0, r0), Ring.round(y1, r1), color);
    }

    private static void strip(List<Vertex> out, Ring lower, Ring upper, int color) {
        for (int i = 0; i < SIDES; i++) {
            quad(out, point(i, lower), point(i, upper), point(i + 1, upper), point(i + 1, lower),
                    i / (float) SIDES, (i + 1f) / SIDES, 1 - lower.y, 1 - upper.y, color);
        }
    }

    private static void bottom(List<Vertex> out, Ring foot) {
        // 底布和侧面共用同一圈边界；底面按平面投影取材质，四边各自保留经纬纹。
        Vector3f normal = new Vector3f(0, -1, 0);
        for (int i = 0; i < SIDES; i += 2) {
            add(out, new Vector3f(), .5f, .5f, normal, CLOTH);
            for (int j = i; j <= i + 2; j++) {
                Vector3f edge = point(j, foot);
                add(out, edge, .5f + edge.x / (2 * (foot.width + foot.corner * 1.06f + .06f)),
                        .5f + edge.z / (2 * (foot.depth + .06f)), normal, CLOTH);
            }
        }
    }

    private static void cap(List<Vertex> out, float y, float radius, int color) {
        Ring ring = Ring.round(y, radius);
        for (int i = 0; i < SIDES; i += 2) {
            var a = point(i, ring);
            var b = point(i + 1, ring);
            var c = point(i + 2, ring);
            var center = new Vector3f(0, y, 0);
            quad(out, center, c, b, a, 0, 1, 1, 0, color);
        }
    }

    private static void rope(List<Vertex> out, Vector3f a, Vector3f b, float radius) {
        // 模型的正面朝局部正 Z，将绳结置于面向玩家的束口一侧。
        a.z = -a.z;
        b.z = -b.z;
        Vector3f direction = new Vector3f(b).sub(a).normalize();
        Vector3f side = new Vector3f(direction).cross(0, 1, 0).normalize().mul(radius);
        Vector3f up = new Vector3f(direction).cross(side).normalize().mul(radius);
        Vector3f[] ends = {side, up, new Vector3f(side).negate(), new Vector3f(up).negate()};
        for (int i = 0; i < 4; i++) {
            var u = ends[i];
            var v = ends[(i + 1) % 4];
            quad(out, new Vector3f(a).add(u), new Vector3f(a).add(v), new Vector3f(b).add(v), new Vector3f(b).add(u),
                    0, .1f, 0, .3f, ROPE);
        }
    }

    private static void quad(List<Vertex> out, Vector3f a, Vector3f b, Vector3f c, Vector3f d,
                             float u, float endU, float v, float endV, int color) {
        Vector3f n = new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a)).normalize();
        add(out, a, u, v, n, color);
        add(out, b, u, endV, n, color);
        add(out, c, endU, endV, n, color);
        add(out, d, endU, v, n, color);
    }

    private static void add(List<Vertex> out, Vector3f p, float u, float v, Vector3f n, int color) {
        float t = Math.max(0, 1 - p.y / .45f);
        out.add(new Vertex(p.x, p.y, p.z, u, v, n.x, n.y, n.z, color, t * t * (3 - 2 * t)));
    }

    private static Vertex[] supportPoints(Vertex[] mesh) {
        var distinct = new LinkedHashMap<Vector3f, Vertex>();
        for (var v : mesh) distinct.putIfAbsent(new Vector3f(v.x, v.y, v.z), v);
        return distinct.values().toArray(Vertex[]::new);
    }

    /**
     * 使用已烘焙的唯一顶点求实际支撑边和最低点，与局部贴地修正采用同一坐标。
     */
    static void support(boolean open, Vector3f up, Vector3f direction, float width, float height,
                        float depth, float cos, float sin, Vector3f result) {
        float foot = 0, floor = 0;
        float riseX = up.x * width, riseZ = up.z * depth, axialHeight = up.y * height;
        float sideX = direction.x * width, sideY = direction.y * height, sideZ = direction.z * depth;
        for (var v : open ? OPEN_HULL : CLOSED_HULL) {
            float cross = riseX * v.x + riseZ * v.z;
            float flatten = cross * v.footWeight;
            if (v.y < .89f) flatten = Math.min(flatten, cross + .90f * axialHeight * v.y);
            float y = cross + axialHeight * v.y - flatten;
            float side = sideX * v.x + sideY * v.y + sideZ * v.z;
            if (v.y == 0) foot = Math.max(foot, side);
            floor = Math.min(floor, cos * y - sin * side);
        }
        result.set(foot, -floor, 0);
    }
}
