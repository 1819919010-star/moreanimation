package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.ILocationModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.*;

/**
 * 只旁读本次原生绘制产生的顶点，不重复绘制，也不写骨骼和动画状态。
 */
public final class YsmBlanketVertexSampler {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int MAX_VERTICES = 65536, MAX_CACHES = 32;
    private static final Map<Object, Buffer> BUFFERS = new WeakHashMap<>();
    private static Method location;
    private static Draft draft;
    private static Pending pending;
    private static boolean unavailable;
    private static long attempts, completed, vertices, failures;

    private static final class Buffer {
        float[] values = new float[4096];
        int count;
        boolean overflow;
        String lastReason = "";
        long reported = -100;

        void reset() {
            count = 0;
            overflow = false;
        }

        void add(double x, double y, double z, float alpha) {
            if (count >= MAX_VERTICES) {
                overflow = true;
                return;
            }
            int at = count++ * 4;
            if (at + 4 > values.length) values = Arrays.copyOf(values, Math.min(MAX_VERTICES * 4, values.length * 2));
            values[at] = (float) x;
            values[at + 1] = (float) y;
            values[at + 2] = (float) z;
            values[at + 3] = alpha;
        }
    }

    private record Pending(Object animatable, Object runtime, EntityMaid maid, Buffer buffer,
                           Matrix4f head, Matrix4f inverseHead) {
    }

    private record Draft(Object animatable, Object runtime, EntityMaid maid, Matrix4f root) {
    }

    private YsmBlanketVertexSampler() {
    }

    public static void clear() {
        pending = null;
        draft = null;
        BUFFERS.clear();
        unavailable = false;
    }

    /**
     * 运行时可能被 YSM 自己缓存，因此结束盖被时主动归还这份顶点数组。
     */
    public static void release(Object runtime) {
        if (runtime == null) return;
        BUFFERS.remove(runtime);
        if (pending != null && pending.runtime == runtime) pending = null;
        if (draft != null && draft.runtime == runtime) draft = null;
    }

    public static Map<String, Long> metrics() {
        long capacity = 0;
        for (Buffer buffer : BUFFERS.values()) capacity += buffer.values.length;
        return Map.of("attempts", attempts, "completed", completed, "vertices", vertices, "failures", failures,
                "buffers", (long) BUFFERS.size(), "retainedFloatCapacity", capacity);
    }

    /**
     * 调用方已验证实际女仆与主世界通道，并取得本帧唯一采样预算。
     */
    public static void prepare(Object animatable, Object runtime, EntityMaid maid, PoseStack rendered) {
        pending = null;
        draft = null;
        if (unavailable) {
            BlanketSupport.captureFailure(maid, runtime, "ysm-stream", maid.getYsmModelId(), "原生采样接口不可用");
            return;
        }
        draft = new Draft(animatable, runtime, maid, new Matrix4f(rendered.last().pose()));
    }

    /**
     * 此时消费者已由原渲染器取得，所有普通姿态也已计算完成。
     */
    public static VertexConsumer forward(VertexConsumer original) {
        Draft next = draft;
        draft = null;
        if (next == null || original == null || unavailable) return original;
        Object runtime = next.runtime;
        EntityMaid maid = next.maid;
        try {
            if (location == null) location = Class.forName("com.elfmcys.yesstevemodel.o0ooO0ooO00oo0o00Oo00000")
                    .getMethod("O0O0o0Oo0Oo00O0OooO00oOo");
            Object value = location.invoke(runtime);
            if (!(value instanceof ILocationModel loc) || loc.headBones().isEmpty()) {
                fail(next, "缺少可靠头部定位链");
                return original;
            }
            PoseStack stack = new PoseStack();
            stack.last().pose().set(next.root);
            if (RenderUtils.prepMatrixForLocator(stack, loc.headBones())) {
                fail(next, "头部缩放为零");
                return original;
            }
            Matrix4f head = new Matrix4f(stack.last().pose());
            float determinant = head.determinant();
            if (!head.isFinite() || !Float.isFinite(determinant) || Math.abs(determinant) < 1e-8f) {
                fail(next, "头部矩阵非有限或退化");
                return original;
            }
            Buffer data = BUFFERS.get(runtime);
            if (data == null) {
                if (BUFFERS.size() >= MAX_CACHES) BUFFERS.clear();
                data = new Buffer();
                BUFFERS.put(runtime, data);
            }
            data.reset();
            attempts++;
            pending = new Pending(next.animatable, runtime, maid, data, head, new Matrix4f(head).invert());
            return new Forwarder(original, data);
        } catch (ReflectiveOperationException | LinkageError error) {
            unavailable = true;
            fail(next, "原生采样接口不匹配");
            BlanketPoseCapture.failed("ysm-stream", error);
        } catch (RuntimeException error) {
            fail(next, "原生采样准备失败");
            BlanketPoseCapture.failed("ysm-stream", error);
        }
        return original;
    }

    /**
     * 在原模型绘制结束、任何骨骼恢复之前，由现有被子采样入口完成快照。
     */
    public static boolean finish(Object animatable) {
        Pending p = pending;
        if (p == null && draft != null && draft.animatable == animatable) {
            Draft skipped = draft;
            draft = null;
            fail(skipped, "主绘制未进入原生顶点提交");
            return true;
        }
        if (p == null || p.animatable != animatable) return false;
        pending = null;
        List<BlanketSupport.Part> parts = List.of();
        String reason = "完成";
        try {
            vertices += p.buffer.count;
            if (p.buffer.overflow) reason = "顶点超过安全上限";
            else if (p.buffer.count == 0) reason = "原生绘制未转发顶点";
            else if ((p.buffer.count & 3) != 0) reason = "原生流不是完整四边面";
            else {
                parts = geometry(p);
                if (parts.isEmpty()) reason = "没有可靠的头部局部几何";
            }
        } catch (RuntimeException error) {
            parts = List.of();
            reason = "几何校验失败：" + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
            BlanketPoseCapture.failed("ysm-stream-geometry", error);
        }
        if (parts.isEmpty()) failures++;
        else completed++;
        long now = p.maid.level().getGameTime();
        if (!reason.equals(p.buffer.lastReason) || BlanketRenderConfig.DEBUG.get() && now - p.buffer.reported >= 80) {
            LOG.info("[blanket-ysm-stream] maid={} model={} vertices={} parts={} result={}",
                    p.maid.getUUID(), p.maid.getYsmModelId(), p.buffer.count, parts.size(), reason);
            p.buffer.lastReason = reason;
            p.buffer.reported = now;
        }
        if (parts.isEmpty())
            BlanketSupport.captureFailure(p.maid, p.runtime, "ysm-stream", p.maid.getYsmModelId(), reason);
        else BlanketSupport.capture(p.maid, p.runtime, "ysm-stream", p.maid.getYsmModelId(), parts);
        return true;
    }

    private static void fail(Draft request, String reason) {
        failures++;
        BlanketSupport.captureFailure(request.maid, request.runtime, "ysm-stream", request.maid.getYsmModelId(), reason);
    }

    public static void discard(Object animatable) {
        if (pending != null && pending.animatable == animatable) pending = null;
        if (draft != null && draft.animatable == animatable) draft = null;
    }

    private static List<BlanketSupport.Part> geometry(Pending p) {
        List<Vec3[]> faces = new ArrayList<>(p.buffer.count / 4);
        Bounds head = new Bounds();
        int headFaces = 0;
        Vector3f local = new Vector3f();
        for (int at = 0; at < p.buffer.count * 4; at += 16) {
            Vec3[] face = new Vec3[4];
            Bounds candidate = new Bounds();
            boolean visible = false, finite = true, nearHead = true;
            for (int j = 0; j < 4; j++) {
                int i = at + j * 4;
                float[] data = p.buffer.values;
                visible |= data[i + 3] > .001f;
                local.set(data[i], data[i + 1], data[i + 2]);
                finite &= local.isFinite();
                face[j] = BlanketSupport.worldPoint(local);
                p.inverseHead.transformPosition(local);
                // 仅取颈部枢轴上方紧凑头盒的可见面，长发、长耳和远处尾巴不决定上缘。
                nearHead &= local.isFinite() && Math.abs(local.x) <= .55f && local.y >= -.045f
                        && local.y <= .8f && Math.abs(local.z) <= .55f;
                candidate.add(local.x, local.y, local.z);
            }
            if (!finite) throw new IllegalArgumentException("原生顶点含非有限坐标");
            if (!visible) continue;
            if (face[1].subtract(face[0]).cross(face[2].subtract(face[0])).lengthSqr() < 1e-12) continue;
            faces.add(face);
            double dx = candidate.maxX - candidate.minX, dy = candidate.maxY - candidate.minY, dz = candidate.maxZ - candidate.minZ;
            // 至少有一块真正的面，不能拿眼睛定位点或退化的零缩放模型补头部。
            if (nearHead && candidate.maxY > .12 && Math.max(dx * dy, Math.max(dx * dz, dy * dz)) > .008) {
                head.merge(candidate);
                headFaces++;
            }
        }
        if (headFaces < 2 || head.maxX - head.minX < .12 || head.maxY - head.minY < .12
                || head.maxZ - head.minZ < .015 || faces.size() < 3) return List.of();
        List<BlanketSupport.Part> result = new ArrayList<>();
        List<Vec3> corners = new ArrayList<>(8);
        for (int k = 0; k < 8; k++) {
            local.set((float) ((k & 1) == 0 ? head.minX : head.maxX), (float) ((k & 2) == 0 ? head.minY : head.maxY),
                    (float) ((k & 4) == 0 ? head.minZ : head.maxZ));
            corners.add(BlanketSupport.worldPoint(p.head.transformPosition(local)));
        }
        result.add(new BlanketSupport.Part("native-head", BlanketSupport.Role.HEAD, corners));
        if (faces.size() < BlanketSupport.MAX_PARTS) {
            for (int i = 0; i < faces.size(); i++) {
                Vec3[] q = faces.get(i);
                // 四边面编码为厚度为零的八角体，保留真实斜面，不把细长尾巴扩大成轴对齐大盒。
                result.add(new BlanketSupport.Part("native-face-" + i, BlanketSupport.Role.BODY,
                        List.of(q[0], q[1], q[3], q[2], q[0], q[1], q[3], q[2])));
            }
        } else {
            // 极复杂模型仅合并相邻面；整段顶点仍参与，不能截断后半段尾巴。
            Map<Long, Bounds> groups = new TreeMap<>();
            double cell = .10;
            for (int pass = 0; pass < 6; pass++, cell *= 2) {
                groups.clear();
                for (Vec3[] face : faces) {
                    Vec3 center = face[0].add(face[1]).add(face[2]).add(face[3]).scale(.25).subtract(p.maid.position());
                    long x = (long) Math.floor(center.x / cell), y = (long) Math.floor(center.y / cell), z = (long) Math.floor(center.z / cell);
                    long key = ((x & 0x1fffffL) << 42) | ((y & 0x1fffffL) << 21) | (z & 0x1fffffL);
                    Bounds bounds = groups.computeIfAbsent(key, ignored -> new Bounds());
                    for (Vec3 v : face) bounds.add(v.x, v.y, v.z);
                }
                if (groups.size() < BlanketSupport.MAX_PARTS) break;
            }
            if (groups.size() >= BlanketSupport.MAX_PARTS)
                throw new IllegalArgumentException("合并后的支撑仍超过安全上限");
            for (var entry : groups.entrySet())
                result.add(new BlanketSupport.Part("native-cell-" + entry.getKey(),
                        BlanketSupport.Role.BODY, entry.getValue().corners()));
        }
        return List.copyOf(result);
    }

    private static final class Bounds {
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;

        void add(double x, double y, double z) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }

        void merge(Bounds b) {
            add(b.minX, b.minY, b.minZ);
            add(b.maxX, b.maxY, b.maxZ);
        }

        List<Vec3> corners() {
            List<Vec3> points = new ArrayList<>(8);
            for (int k = 0; k < 8; k++)
                points.add(new Vec3((k & 1) == 0 ? minX : maxX,
                        (k & 2) == 0 ? minY : maxY, (k & 4) == 0 ? minZ : maxZ));
            return points;
        }
    }

    /**
     * 1.21 的顶点提交没有 endVertex；位置先记入，后续颜色只补充当前顶点的可见性。
     */
    private static final class Forwarder implements VertexConsumer {
        private final VertexConsumer delegate;
        private final Buffer data;
        private int current = -1;

        Forwarder(VertexConsumer delegate, Buffer data) {
            this.delegate = delegate;
            this.data = data;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            delegate.addVertex(x, y, z);
            current = data.count < MAX_VERTICES ? data.count * 4 : -1;
            data.add(x, y, z, 1);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            delegate.setColor(r, g, b, a);
            if (current >= 0) data.values[current + 3] = a / 255f;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            delegate.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            delegate.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            delegate.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            delegate.setNormal(x, y, z);
            return this;
        }

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v,
                              int overlay, int light, float nx, float ny, float nz) {
            delegate.addVertex(x, y, z, color, u, v, overlay, light, nx, ny, nz);
            data.add(x, y, z, (color >>> 24) / 255f);
            current = -1;
        }
    }
}
