package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.compat.ysm.YsmAccess;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Function;

/**
 * 独立只读后端；失配只使被子退回保守轮廓，不改 YSM 原动画或恢复顺序。
 */
public final class YsmBlanketPoseCapture {
    private static Method entity, model, bones, name, locate, hidden, childrenHidden;
    private static boolean unavailable;
    private static final int MAX_MODEL_CACHES = 128;
    private static final Map<Object, Layout> CACHE = new WeakHashMap<>();

    private record Layout(Object source, Object first, int size, long stamp, String modelId, List<Node> roots,
                          int roles) {
    }

    private static final class Node {
        final String name;
        final String parent;
        final Object raw;
        final ILocationBone pose;
        final BlanketSupport.Role role;
        final List<List<Vector3f>> cubes;
        final List<Node> children = new ArrayList<>();

        Node(GroomingYsm.Shape shape, Object raw, ILocationBone pose, BlanketSupport.Role role) {
            name = shape.name();
            parent = shape.parent();
            this.raw = raw;
            this.pose = pose;
            this.role = role;
            if (role == BlanketSupport.Role.IGNORE) {
                cubes = List.of();
                return;
            }
            List<List<Vector3f>> points = new ArrayList<>(shape.cubes().size());
            for (Vector3f[] cube : shape.cubes()) points.add(Arrays.asList(cube));
            cubes = List.copyOf(points);
        }
    }

    private YsmBlanketPoseCapture() {
    }

    /**
     * 仅释放被子的只读绑定；梳毛和原动画桥的缓存仍由各自生命周期管理。
     */
    public static void clear() {
        CACHE.clear();
        unavailable = false;
        YsmBlanketVertexSampler.clear();
    }

    private static void initialize() throws ReflectiveOperationException {
        if (entity != null) return;
        var access = YsmAccess.require();
        model = access.model;
        bones = access.bones;
        name = access.name;
        locate = access.locate;
        // 槽位 9/10 是本体与子树隐藏；槽位 11 为变换跟踪，不能用于隐藏判断。
        hidden = access.hidden;
        childrenHidden = access.childrenHidden;
        entity = access.entity;
    }

    public static void release(Object runtime) {
        CACHE.remove(runtime);
        YsmBlanketVertexSampler.release(runtime);
    }

    public static void capture(Object animatable, PoseStack rendered, MultiBufferSource buffers) {
        if (unavailable) return;
        EntityMaid maid = null;
        Object runtime = null;
        boolean requested = false;
        String failure = null;
        List<BlanketSupport.Part> result = null;
        try {
            initialize();
            Object actualEntity = entity.invoke(animatable);
            if (!(actualEntity instanceof EntityMaid actual) || !BlanketSupport.accepts(actual, buffers)) return;
            maid = actual;
            runtime = model.invoke(animatable);
            if (runtime == null || !BlanketSupport.wantsCapture(maid, runtime, maid.getYsmModelId())) return;
            requested = true;
            result = new ArrayList<>();
            String modelId = maid.getYsmModelId();
            Layout layout = currentLayout(runtime, modelId);
            if (layout.roles != 3) {
                requested = false;
                YsmBlanketVertexSampler.prepare(animatable, runtime, maid, rendered);
                return;
            }
            PoseStack stack = new PoseStack();
            stack.last().pose().set(rendered.last().pose());
            // 每个父节点只计算一次最终矩阵，多个尾节和立方体共用这条遍历结果。
            boolean hood = BlanketSupport.needsHeadDetails(maid);
            for (Node root : layout.roots) visit(root, stack, result, hood, 0);
        } catch (ReflectiveOperationException | LinkageError error) {
            unavailable = true;
            if (result != null) result.clear();
            BlanketPoseCapture.failed("ysm", error);
            failure = "可读几何接口不可用：" + error.getClass().getSimpleName();
        } catch (Exception error) {
            if (result != null) result.clear();
            BlanketPoseCapture.failed("ysm-geometry", error);
            failure = "可读几何采样失败：" + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
        } finally {
            if (requested && maid != null && runtime != null) {
                if (failure != null) BlanketSupport.captureFailure(maid, runtime, "ysm", maid.getYsmModelId(), failure);
                else
                    BlanketSupport.capture(maid, runtime, "ysm", maid.getYsmModelId(), result == null ? List.of() : List.copyOf(result));
            }
        }
    }

    private static Layout currentLayout(Object runtime, String modelId) throws Exception {
        Map<?, ?> source = (Map<?, ?>) bones.invoke(runtime);
        if (source.size() > 8192) return new Layout(source, null, source.size(), 0, modelId, List.of(), 0);
        Object first = null;
        long stamp = 0;
        for (Object raw : source.values()) {
            if (first == null) first = raw;
            stamp += System.identityHashCode(raw);
        }
        Layout layout = CACHE.get(runtime);
        if (layout == null || layout.source != source || layout.first != first || layout.size != source.size()
                || layout.stamp != stamp || !layout.modelId.equals(modelId)) {
            layout = layout(runtime, source, first, stamp, modelId);
            // 弱键之外再限制数量，持续换皮肤也不会让本实验长期保留全部旧绑定。
            if (CACHE.size() >= MAX_MODEL_CACHES) CACHE.clear();
            CACHE.put(runtime, layout);
        }
        return layout;
    }

    private static Layout layout(Object runtime, Map<?, ?> source, Object first, long stamp, String modelId) throws Exception {
        Map<String, Object> actual = new HashMap<>();
        for (Object raw : source.values()) actual.put((String) name.invoke(raw), raw);
        Map<String, ILocationBone> poses = new TreeMap<>();
        for (var entry : actual.entrySet()) poses.put(entry.getKey(), (ILocationBone) locate.invoke(entry.getValue()));
        var geometry = GroomingYsm.blanketGeometry(modelId, poses);
        List<Node> roots = new ArrayList<>();
        int roles = 0;
        if (geometry != null) {
            String head = BlanketPoseCapture.head(geometry.keySet());
            Function<String, String> parent = n -> geometry.containsKey(n) ? geometry.get(n).parent() : "";
            Map<String, Node> nodes = new TreeMap<>();
            for (var shape : geometry.values()) {
                Object raw = actual.get(shape.name());
                ILocationBone pose = poses.get(shape.name());
                if (raw == null || pose == null)
                    return new Layout(source, first, source.size(), stamp, modelId, List.of(), 0);
                Node node = new Node(shape, raw, pose, BlanketPoseCapture.role(shape.name(), head, parent));
                nodes.put(shape.name(), node);
                if (node.role != BlanketSupport.Role.HEAD_DETAIL && !node.cubes.isEmpty()) roles |= node.role == BlanketSupport.Role.HEAD ? 1 : 2;
            }
            for (var node : nodes.values()) {
                Node p = nodes.get(node.parent);
                if (p == null) roots.add(node);
                else p.children.add(node);
            }
        }
        return new Layout(source, first, source.size(), stamp, modelId, List.copyOf(roots), roles);
    }

    private static void visit(Node node, PoseStack stack, List<BlanketSupport.Part> result, boolean hood, int depth) throws ReflectiveOperationException {
        ILocationBone pose = node.pose;
        if (depth > 128) throw new IllegalArgumentException("骨骼层级超过安全上限");
        if (Math.abs(pose.getScaleX() * pose.getScaleY() * pose.getScaleZ()) < 1e-8f) return;
        stack.pushPose();
        RenderUtils.prepMatrixForBone(stack, pose);
        if ((hood || node.role != BlanketSupport.Role.HEAD_DETAIL) && !node.cubes.isEmpty() && !(Boolean) hidden.invoke(node.raw))
            for (var cube : node.cubes) {
                if (result.size() >= BlanketPoseCapture.MAX_PARTS)
                    throw new IllegalArgumentException("可读支撑几何超过安全上限");
                // 共用几何资料的八角点已经使用格单位；最终父链包含模型比例和睡姿。
                BlanketPoseCapture.add(result, node.name, node.role, stack.last().pose(), cube);
            }
        if (!(Boolean) childrenHidden.invoke(node.raw))
            for (Node child : node.children) visit(child, stack, result, hood, depth + 1);
        stack.popPose();
    }
}
