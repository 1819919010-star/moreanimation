package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.*;

public final class TailHitProjection {
    public record ModelKey(Object runtime, Object texture) {
    }

    public record Target(String id, Vec3 center, AABB fluff, double x, double y, double radius,
                         double depth, List<AABB> grabVolumes, List<Vec3> corners, Basis basis) {
    }

    public record Basis(Vec3 origin, Matrix4f linear) {
        Vec3 axis(float x, float y, float z) {
            var v = linear.transformDirection(new Vector3f(x, y, z));
            return new Vec3(v.x, v.y, v.z).normalize();
        }

        Vec3 movePoint(Vec3 point, Basis next) {
            Vec3 d = point.subtract(origin);
            var v = new Matrix4f(linear).invert().transformDirection(new Vector3f((float) d.x, (float) d.y, (float) d.z));
            next.linear.transformDirection(v);
            return next.origin.add(v.x, v.y, v.z);
        }
    }

    private record Frame(Matrix4f inverseProjection, Vec3 camera, Object level, EntityMaid entity, UUID uuid,
                         UUID session, int width, int height, int pixelsX, int pixelsY) {
    }

    public record Grab(String tail, Vec3 point, Vec3 normal, Vec3 origin, Basis basis, Frame frame, boolean precise) {
        // 本版 Gecko 与 YSM 都以 rotationY - yaw 应用，正偏航对应父级负 X。
        public Vec3 right() {
            return basis.axis(-1, 0, 0);
        }

        public Vec3 up() {
            return basis.axis(0, 1, 0);
        }
    }

    private static final int[][] FACES = {{0, 2, 6, 4}, {1, 5, 7, 3}, {0, 4, 5, 1}, {2, 3, 7, 6}, {0, 1, 3, 2}, {4, 6, 7, 5}};
    private static Frame frame;
    private static List<Target> targets = List.of();
    private static Vec3 cameraOrigin = Vec3.ZERO;
    private static long capturedAt;
    private static int capturedId = -1, width, height;
    private static Object identity;
    private static String form;

    public static void clear() {
        targets = List.of();
        capturedId = -1;
        identity = null;
        form = null;
        frame = null;
    }

    public static void capture(int id, Object model, TailGroups.Layout layout, Map<String, List<Vector3f>> parts) {
        capture(id, model, layout, parts, Map.of());
    }

    public static void capture(int id, Object model, TailGroups.Layout layout, Map<String, List<Vector3f>> parts,
                               Map<String, Matrix4f> parents) {
        if (!EffectRenderContext.mainMaid(id) || !TailInteractionState.wantsAnchors(id)) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(id) instanceof EntityMaid maid) || maid.isRemoved() || !maid.isAlive())
            return;
        cameraOrigin = mc.gameRenderer.getMainCamera().getPosition();
        int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix());
        float determinant = projection.determinant();
        if (!projection.isFinite() || !Float.isFinite(determinant) || Math.abs(determinant) < 1e-9) {
            frame = null;
            targets = List.of();
            return;
        }
        Matrix4f inverse = new Matrix4f(projection).invert();
        if (!inverse.isFinite()) {
            frame = null;
            targets = List.of();
            return;
        }
        Frame next = new Frame(inverse, cameraOrigin, mc.level, maid, maid.getUUID(),
                InteractionAnimationGuard.session(maid), w, h, mc.getWindow().getWidth(), mc.getWindow().getHeight());
        List<Target> result = new ArrayList<>();
        List<String> visibleGroups = new ArrayList<>();
        for (var group : layout.groups()) {
            List<AABB> volumes = new ArrayList<>();
            List<Vec3> corners = new ArrayList<>();
            AABB fluff = null;
            List<Vector3f> fluffPoints = null;
            double best = -1;
            for (int i = 0; i < group.chain().size(); i++) {
                List<Vector3f> points = parts.get(group.chain().get(i));
                if (points == null || points.isEmpty()) continue;
                AABB box = worldBounds(points);
                if (box == null) continue;
                volumes.add(box);
                for (var p : points) corners.add(world(p));

                if (group.chain().size() > 2 && i == 0) continue;
                double size = box.getXsize() * box.getYsize() * box.getZsize();
                if (size > best) {
                    best = size;
                    fluff = box;
                    fluffPoints = points;
                }
            }

            if (fluff == null && !volumes.isEmpty()) {
                for (String bone : group.chain()) {
                    var points = parts.get(bone);
                    if (points == null || points.isEmpty()) continue;
                    AABB box = worldBounds(points);
                    if (box == null) continue;
                    fluff = box;
                    fluffPoints = points;
                    break;
                }
            }
            if (fluff == null) continue;
            visibleGroups.add(group.id());
            Vector3f mid = new Vector3f();
            for (var p : fluffPoints) mid.add(p);
            mid.div(fluffPoints.size());
            double[] center = project(projection, mid, w, h);
            if (center == null) center = new double[]{Double.NaN, Double.NaN};
            double minX = Double.POSITIVE_INFINITY, minY = minX, maxX = -minX, maxY = -minX;
            for (var p : fluffPoints) {
                double[] s = project(projection, p, w, h);
                if (s == null) continue;
                minX = Math.min(minX, s[0]);
                maxX = Math.max(maxX, s[0]);
                minY = Math.min(minY, s[1]);
                maxY = Math.max(maxY, s[1]);
            }
            double r = Math.max(h * .022, Math.min(h * .10, Math.min(maxX - minX, maxY - minY) * .35));
            if (!Double.isFinite(r)) continue;
            Vec3 world = world(mid);
            result.add(new Target(group.id(), world, fluff, center[0], center[1], r,
                    world.distanceTo(cameraOrigin), List.copyOf(volumes), List.copyOf(corners), basis(parents.get(group.id()))));
        }

        String visible = visibleGroups.stream().sorted().reduce("", (a, b) -> a + "/" + b);
        if (identity != null && (!Objects.equals(identity, model) || !Objects.equals(form, visible)
                || frame != null && (frame.level != next.level || frame.entity != next.entity || !frame.uuid.equals(next.uuid)
                || !Objects.equals(frame.session, next.session)))) {
            TailInteractionState.modelChanged();
            clear();
            return;
        }
        if (identity == null && !result.isEmpty()) {
            identity = model;
            form = visible;
        }
        targets = List.copyOf(result);
        frame = next;
        capturedAt = Util.getMillis();
        capturedId = id;
        width = w;
        height = h;
        if (result.size() == 1) TailInteractionState.selectDefault(result.get(0).id());
    }

    private static Basis basis(Matrix4f parent) {
        if (parent == null) return null;
        // 本版父级矩阵已经处于相机相对世界空间，不能再乘逆视图或重复换算模型单位。
        Matrix4f m = new Matrix4f(parent);
        float determinant = m.determinant();
        if (!m.isFinite() || !Float.isFinite(determinant) || Math.abs(determinant) < 1e-9) return null;
        Vec3 origin = cameraOrigin.add(m.m30(), m.m31(), m.m32());
        m.setTranslation(0, 0, 0);
        return new Basis(origin, m);
    }

    private static Vec3 world(Vector3f p) {
        // 1.21 的实体 PoseStack 已是相机相对世界坐标，不能再反转一次视角旋转。
        return cameraOrigin.add(p.x, p.y, p.z);
    }

    private static AABB worldBounds(List<Vector3f> points) {
        double ax = Double.POSITIVE_INFINITY, ay = ax, az = ax, bx = -ax, by = -ax, bz = -ax;
        for (var p : points) {
            Vec3 v = world(p);
            if (!Double.isFinite(v.x + v.y + v.z)) return null;
            ax = Math.min(ax, v.x);
            ay = Math.min(ay, v.y);
            az = Math.min(az, v.z);
            bx = Math.max(bx, v.x);
            by = Math.max(by, v.y);
            bz = Math.max(bz, v.z);
        }
        return new AABB(ax, ay, az, bx, by, bz);
    }

    private static double[] project(Matrix4f projection, Vector3f p, int w, int h) {
        Vector4f v = projection.transform(new Vector4f(p, 1));
        if (!v.isFinite() || v.w < .0001 || v.z < -v.w || v.z > v.w) return null;
        return new double[]{(v.x / v.w + 1) * .5 * w, (1 - v.y / v.w) * .5 * h};
    }

    public static List<Target> current() {
        var mc = Minecraft.getInstance();
        return TailInteractionState.wantsAnchors(capturedId) && Util.getMillis() - capturedAt < 350 && frame != null
                && frame.level == mc.level && mc.level != null && mc.level.getEntity(capturedId) instanceof EntityMaid maid
                && frame.entity == maid && !maid.isRemoved() && maid.isAlive() && frame.uuid.equals(maid.getUUID())
                && Objects.equals(frame.session, InteractionAnimationGuard.session(maid)) && windowMatches(frame) ? targets : List.of();
    }

    public static Target find(String id) {
        return current().stream().filter(t -> t.id.equals(id)).findFirst().orElse(null);
    }

    public static boolean stale() {
        return Util.getMillis() - capturedAt > 1000;
    }

    public static Target hit(double x, double y) {
        Target chosen = null;
        double best = Double.POSITIVE_INFINITY;
        for (var t : current()) {
            double d = Math.hypot(x - t.x, y - t.y) / t.radius;
            double score = d + t.depth * .015;
            if (d <= 1.15 && score < best) {
                best = score;
                chosen = t;
            }
        }
        if (chosen != null) return chosen;

        var ray = ray(x, y);
        if (ray == null) return null;
        Vec3 start = ray.origin(), end = start.add(ray.direction().scale(12));
        best = Double.POSITIVE_INFINITY;
        for (var t : current())
            for (var box : t.grabVolumes) {
                var hit = box.inflate(.025).clip(start, end);
                if (hit.isPresent()) {
                    double d = hit.get().distanceToSqr(start);
                    if (d < best) {
                        best = d;
                        chosen = t;
                    }
                }
            }
        return chosen;
    }

    public static TailGrabMath.Ray ray(double x, double y) {
        if (current().isEmpty()) return null;
        // 鼠标与热点同为 GUI 坐标，只在反投影时归一化一次；不读取设置项 FOV。
        return TailGrabMath.ray(frame.inverseProjection, frame.camera, x, y, width, height);
    }

    private static boolean windowMatches(Frame f) {
        var w = Minecraft.getInstance().getWindow();
        return f.width == w.getGuiScaledWidth() && f.height == w.getGuiScaledHeight()
                && f.pixelsX == w.getWidth() && f.pixelsY == w.getHeight();
    }

    public static boolean invalid(Grab grab) {
        return grab == null || frame == null || !windowMatches(grab.frame) || grab.frame.level != frame.level
                || grab.frame.entity != frame.entity || !grab.frame.uuid.equals(frame.uuid)
                || !Objects.equals(grab.frame.session, frame.session) || find(grab.tail) == null;
    }

    public static boolean needsRebase(Grab grab) {
        var t = find(grab.tail);
        if (t == null || t.basis == null) return true;
        return frame.camera.distanceToSqr(grab.frame.camera) > 1e-8
                || !frame.inverseProjection.equals(grab.frame.inverseProjection, 1e-5f)
                || t.basis.origin.distanceToSqr(grab.basis.origin) > 1e-8
                || !t.basis.linear.equals(grab.basis.linear, 1e-5f);
    }

    public static Grab grab(Target target, double x, double y, Grab previous) {
        var ray = ray(x, y);
        var centerRay = ray(width * .5, height * .5);
        if (ray == null || centerRay == null || target == null || target.basis == null) return null;
        Vec3 point = target.center;
        boolean precise = false;
        if (previous != null) point = previous.basis.movePoint(previous.point, target.basis);
        else {
            double best = Double.POSITIVE_INFINITY;
            var p = target.corners;
            for (int i = 0; i + 7 < p.size(); i += 8)
                for (var face : FACES) {
                    best = Math.min(best, TailGrabMath.triangle(ray, p.get(i + face[0]), p.get(i + face[1]), p.get(i + face[2])));
                    best = Math.min(best, TailGrabMath.triangle(ray, p.get(i + face[0]), p.get(i + face[2]), p.get(i + face[3])));
                }
            if (Double.isFinite(best)) {
                point = ray.origin().add(ray.direction().scale(best));
                precise = true;
            }
        }
        // 宽容圈选中但未击中表面时，保留中心深度的平面参考，不声称它是表面命中。
        Vec3 normal = centerRay.direction(), origin = TailGrabMath.plane(ray, point, normal);
        return origin == null ? null : new Grab(target.id, point, normal, origin, target.basis, frame, previous == null ? precise : previous.precise);
    }

    public static Vec3 drag(Grab grab, double x, double y) {
        return TailGrabMath.plane(ray(x, y), grab.point, grab.normal);
    }

    public static void draw(GuiGraphics g, double x, double y) {
        Target hovered = TailInteractionState.isSniffing() ? null : hit(x, y);
        for (var t : current()) {
            if (!Double.isFinite(t.x + t.y)) continue;
            boolean selected = t.id.equals(TailInteractionState.selectedTail());
            int color = selected ? 0xFFF5BA52 : t == hovered ? 0xFFFFFFFF : 0x709CDDDD;
            for (int i = 0; i < 64; i++) {
                double a = i * Math.PI / 32;
                int px = (int) (t.x + Math.cos(a) * t.radius), py = (int) (t.y + Math.sin(a) * t.radius);
                g.fill(px, py, px + (selected ? 2 : 1), py + (selected ? 2 : 1), color);
            }
        }
    }
}
