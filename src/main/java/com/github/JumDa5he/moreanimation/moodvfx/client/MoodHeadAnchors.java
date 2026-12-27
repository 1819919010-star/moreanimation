package com.github.JumDa5he.moreanimation.moodvfx.client;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmAccess;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.ILocationModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 只读最终头部姿态；布局随资源修订更新，普通帧只遍历头部父链。
 */
public final class MoodHeadAnchors {
    private static final int MAX_LAYOUTS = 128, MAX_CHAIN = 64, MAX_BONES = 8192;
    private static final Map<AnimatedGeoModel, GeckoLayout> GECKO = new WeakHashMap<>();
    private static final Map<Object, YsmLayout> YSM = new WeakHashMap<>();
    private static final PoseStack WORK = new PoseStack();
    private static final Vector3f POINT = new Vector3f(), AXIS = new Vector3f();
    private static Method entity, model, bones, name, location, locate, hidden, childrenHidden;
    private static boolean ysmUnavailable;

    private record Bounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        float width() {
            return maxX - minX;
        }
    }

    private record GeckoLayout(Object revision, Object source, List<AnimatedGeoBone> chain, Bounds top) {
    }

    private record Node(Object key, Object raw, ILocationBone pose) {
    }

    private record YsmLayout(Object source, int size, String modelId, Object locator,
                             List<Node> chain, Bounds top) {
    }

    private MoodHeadAnchors() {
    }

    /**
     * 在资源重载和退出世界时释放自己的布局，不触碰任何动画或交互缓存。
     */
    public static void clear() {
        GECKO.clear();
        YSM.clear();
        ysmUnavailable = false;
    }

    public static void gecko(EntityMaid maid, AnimatedGeoModel current, PoseStack rendered,
                             MultiBufferSource buffers) {
        if (maid.isYsmModel() || current == null || !MoodVisualClient.wantsAnchors(maid, buffers)) return;
        MoodVisualClient.captureMissing(maid);
        GeckoLayout layout = GECKO.get(current);
        if (layout == null || layout.revision != current.geoModel() || layout.source != current.bones()
                || !current(layout, current)) {
            layout = geckoLayout(current);
            if (GECKO.size() >= MAX_LAYOUTS) GECKO.clear();
            GECKO.put(current, layout);
        }
        if (layout.top == null || layout.chain.isEmpty()) return;
        reset(rendered);
        for (int i = 0; i < layout.chain.size(); i++) {
            AnimatedGeoBone bone = layout.chain.get(i);
            boolean last = i == layout.chain.size() - 1;
            if (!scaleValid(bone) || !last && bone.childBonesAreHiddenToo()
                    || last && (bone.isHidden() || bone.cubesAreHidden())) return;
            RenderUtils.prepMatrixForBone(WORK, bone);
        }
        publish(maid, layout.top, "tlm");
    }

    private static boolean current(GeckoLayout layout, AnimatedGeoModel model) {
        for (AnimatedGeoBone node : layout.chain) if (model.bones().get(node.getName()) != node) return false;
        return true;
    }

    private static GeckoLayout geckoLayout(AnimatedGeoModel model) {
        var source = model.bones();
        if (source.size() > MAX_BONES) return new GeckoLayout(model.geoModel(), source, List.of(), null);
        AnimatedGeoBone head = null;
        if (!model.headBones().isEmpty()) head = model.headBones().get(model.headBones().size() - 1);
        if (head == null) for (var bone : source.values()) {
            if (headPriority(bone.getName()) < (head == null ? 100 : headPriority(head.getName()))) head = bone;
        }
        if (head == null) return new GeckoLayout(model.geoModel(), source, List.of(), null);
        AnimatedGeoBone chosen = head;
        Bounds top = geckoBounds(head);
        // 头部容器没有实体几何时，只允许明确的脸/头子骨，不把耳朵和装饰算作整个头。
        if (top == null) for (var candidate : source.values()) {
            if (headPriority(candidate.getName()) >= 100 || !descendant(candidate, head)) continue;
            Bounds bounds = geckoBounds(candidate);
            if (bounds != null && (top == null || bounds.width() > top.width())) {
                chosen = candidate;
                top = bounds;
            }
        }
        LinkedList<AnimatedGeoBone> chain = new LinkedList<>();
        var raw = chosen.geoBone();
        while (raw != null && chain.size() < MAX_CHAIN) {
            var animated = source.get(raw.name());
            if (animated == null || chain.contains(animated))
                return new GeckoLayout(model.geoModel(), source, List.of(), null);
            chain.addFirst(animated);
            raw = raw.parent();
        }
        if (raw != null) return new GeckoLayout(model.geoModel(), source, List.of(), null);
        return new GeckoLayout(model.geoModel(), source, List.copyOf(chain), top);
    }

    private static boolean descendant(AnimatedGeoBone candidate, AnimatedGeoBone head) {
        var raw = candidate.geoBone();
        for (int depth = 0; raw != null && depth < MAX_CHAIN; depth++, raw = raw.parent())
            if (raw == head.geoBone()) return true;
        return false;
    }

    private static Bounds geckoBounds(AnimatedGeoBone bone) {
        var mesh = bone.geoBone().cubes();
        if (mesh.getCubeCount() == 0 || mesh.getCubeCount() > 512) return null;
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        Vector3f p = new Vector3f();
        for (int cube = 0; cube < mesh.getCubeCount(); cube++)
            for (int corner = 0; corner < 8; corner++) {
                p.set(mesh.position(cube));
                if ((corner & 1) != 0) p.add(mesh.dx(cube));
                if ((corner & 2) != 0) p.add(mesh.dy(cube));
                if ((corner & 4) != 0) p.add(mesh.dz(cube));
                if (!p.isFinite()) return null;
                min.min(p);
                max.max(p);
            }
        return bounds(min, max);
    }

    public static void ysm(Object animatable, PoseStack rendered, MultiBufferSource buffers) {
        if (ysmUnavailable || !MoodVisualClient.hasStates()) return;
        try {
            initializeYsm();
            Object actual = entity.invoke(animatable);
            if (!(actual instanceof EntityMaid maid) || !maid.isYsmModel()
                    || !MoodVisualClient.wantsAnchors(maid, buffers)) return;
            MoodVisualClient.captureMissing(maid);
            Object runtime = model.invoke(animatable);
            if (runtime == null) return;
            var source = (Map<?, ?>) bones.invoke(runtime);
            Object locator = location.invoke(runtime);
            YsmLayout layout = YSM.get(runtime);
            if (layout == null || layout.source != source || layout.size != source.size()
                    || layout.locator != locator || !layout.modelId.equals(maid.getYsmModelId()) || !current(layout, source)) {
                try {
                    layout = ysmLayout(runtime, source, locator, maid.getYsmModelId());
                } catch (Exception ex) {
                    // 单个模型缺失资料只缓存这一个失败结果，不连带关闭其他女仆的头部采样。
                    layout = new YsmLayout(source, source.size(), maid.getYsmModelId(), locator, List.of(), null);
                    org.apache.logging.log4j.LogManager.getLogger().debug("情绪特效无法读取模型 {} 的头部几何，使用实体高度", maid.getYsmModelId(), ex);
                }
                if (YSM.size() >= MAX_LAYOUTS) YSM.clear();
                YSM.put(runtime, layout);
            }
            if (layout.top == null || layout.chain.isEmpty()) return;
            reset(rendered);
            for (int i = 0; i < layout.chain.size(); i++) {
                Node node = layout.chain.get(i);
                boolean last = i == layout.chain.size() - 1;
                if (!scaleValid(node.pose) || !last && (Boolean) childrenHidden.invoke(node.raw)
                        || last && (Boolean) hidden.invoke(node.raw)) return;
                RenderUtils.prepMatrixForBone(WORK, node.pose);
            }
            publish(maid, layout.top, "ysm");
        } catch (ReflectiveOperationException | LinkageError ex) {
            ysmUnavailable = true;
            org.apache.logging.log4j.LogManager.getLogger().warn("情绪特效的 YSM 头部采样不可用，改用实体高度且保留原动画", ex);
        } catch (Exception ex) {
            ysmUnavailable = true;
            org.apache.logging.log4j.LogManager.getLogger().warn("情绪特效的头部几何不可用，改用实体高度且保留原动画", ex);
        }
    }

    private static void initializeYsm() throws ReflectiveOperationException {
        if (entity != null) return;
        var access = YsmAccess.require();
        model = access.model;
        bones = access.bones;
        name = access.name;
        location = access.location;
        hidden = access.hidden;
        childrenHidden = access.childrenHidden;
        locate = access.locate;
        entity = access.entity;
    }

    private static boolean current(YsmLayout layout, Map<?, ?> source) {
        for (Node node : layout.chain) if (source.get(node.key) != node.raw) return false;
        return true;
    }

    private static YsmLayout ysmLayout(Object runtime, Map<?, ?> source, Object locator, String modelId) throws Exception {
        if (source.size() > MAX_BONES) return new YsmLayout(source, source.size(), modelId, locator, List.of(), null);
        Map<String, Node> named = new HashMap<>();
        Map<String, ILocationBone> poses = new HashMap<>();
        Map<ILocationBone, String> names = new IdentityHashMap<>();
        for (var entry : source.entrySet()) {
            Object raw = entry.getValue();
            String boneName = (String) name.invoke(raw);
            Object located = locate.invoke(raw);
            if (!(located instanceof ILocationBone pose)) continue;
            named.put(boneName, new Node(entry.getKey(), raw, pose));
            poses.put(boneName, pose);
            names.put(pose, boneName);
        }
        List<? extends ILocationBone> headChain = locator instanceof ILocationModel loc ? loc.headBones() : List.of();
        String head = headChain.isEmpty() ? null : names.get(headChain.get(headChain.size() - 1));
        if (head == null) for (String candidate : named.keySet())
            if (headPriority(candidate) < (head == null ? 100 : headPriority(head))) head = candidate;
        if (head == null) return new YsmLayout(source, source.size(), modelId, locator, List.of(), null);
        // 复用项目已有的只读几何资料；此调用只发生在模型绑定修订变化时，不在普通帧解析资源。
        var geometry = GroomingYsm.geometry(runtime, modelId, poses, named.get(head).raw);
        if (geometry == null) return new YsmLayout(source, source.size(), modelId, locator, List.of(), null);
        String chosen = head;
        Bounds top = ysmBounds(geometry.get(head));
        if (top == null) for (var candidate : geometry.values()) {
            if (!named.containsKey(candidate.name()) || headPriority(candidate.name()) >= 100
                    || !descendant(candidate.name(), head, geometry)) continue;
            Bounds bounds = ysmBounds(candidate);
            if (bounds != null && (top == null || bounds.width() > top.width())) {
                chosen = candidate.name();
                top = bounds;
            }
        }
        List<Node> chain = new ArrayList<>();
        if (chosen.equals(head) && !headChain.isEmpty()) {
            for (var pose : headChain) {
                Node node = named.get(names.get(pose));
                if (node == null || chain.size() >= MAX_CHAIN)
                    return new YsmLayout(source, source.size(), modelId, locator, List.of(), null);
                chain.add(node);
            }
        } else {
            LinkedList<Node> parents = new LinkedList<>();
            String current = chosen;
            while (!current.isEmpty() && parents.size() < MAX_CHAIN) {
                Node node = named.get(current);
                var shape = geometry.get(current);
                if (node == null || shape == null || parents.contains(node))
                    return new YsmLayout(source, source.size(), modelId, locator, List.of(), null);
                parents.addFirst(node);
                current = shape.parent();
            }
            if (!current.isEmpty()) return new YsmLayout(source, source.size(), modelId, locator, List.of(), null);
            chain.addAll(parents);
        }
        return new YsmLayout(source, source.size(), modelId, locator, List.copyOf(chain), top);
    }

    private static boolean descendant(String candidate, String head, Map<String, GroomingYsm.Shape> geometry) {
        for (int depth = 0; depth < MAX_CHAIN && !candidate.isEmpty(); depth++) {
            if (candidate.equals(head)) return true;
            var shape = geometry.get(candidate);
            if (shape == null) return false;
            candidate = shape.parent();
        }
        return false;
    }

    private static Bounds ysmBounds(GroomingYsm.Shape shape) {
        if (shape == null || shape.cubes().isEmpty() || shape.cubes().size() > 512) return null;
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        for (Vector3f[] cube : shape.cubes())
            for (Vector3f p : cube) {
                if (!p.isFinite()) return null;
                min.min(p);
                max.max(p);
            }
        return bounds(min, max);
    }

    private static Bounds bounds(Vector3f min, Vector3f max) {
        float width = max.x - min.x, height = max.y - min.y;
        if (!min.isFinite() || !max.isFinite() || width < .02f || height < .02f || width > 4 || height > 4) return null;
        return new Bounds(min.x, min.y, min.z, max.x, max.y, max.z);
    }

    private static int headPriority(String name) {
        String n = name.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
        return switch (n) {
            case "head" -> 0;
            case "mhead" -> 1;
            case "allhead" -> 2;
            case "head2" -> 3;
            case "headbase" -> 4;
            case "face" -> 5;
            default -> 100;
        };
    }

    private static boolean scaleValid(ILocationBone bone) {
        float volume = bone.getScaleX() * bone.getScaleY() * bone.getScaleZ();
        return Float.isFinite(volume) && Math.abs(volume) > 1e-8f;
    }

    private static void reset(PoseStack rendered) {
        WORK.last().pose().set(rendered.last().pose());
        WORK.last().normal().set(rendered.last().normal());
    }

    private static void publish(EntityMaid maid, Bounds top, String backend) {
        Matrix4f matrix = WORK.last().pose();
        if (!matrix.isFinite()) return;
        float width = matrix.transformDirection(AXIS.set(top.width(), 0, 0)).length();
        if (!Float.isFinite(width) || width < .025f || width > 6) return;
        // 局部角点已经是格单位；当前矩阵包含模型缩放，世界与相机位移只由同一入口换算一次。
        Vec3 center = EffectRenderContext.world(matrix.transformPosition(POINT.set(
                (top.minX + top.maxX) * .5f, (top.minY + top.maxY) * .5f, (top.minZ + top.maxZ) * .5f)));
        double highest = Double.NEGATIVE_INFINITY;
        // 根骨可能翻转 Y，睡姿也可能侧躺；顶部必须比较最终世界高度，不能直接使用局部 maxY。
        for (int corner = 0; corner < 8; corner++) {
            Vec3 point = EffectRenderContext.world(matrix.transformPosition(POINT.set(
                    (corner & 1) == 0 ? top.minX : top.maxX,
                    (corner & 2) == 0 ? top.minY : top.maxY,
                    (corner & 4) == 0 ? top.minZ : top.maxZ)));
            if (!Double.isFinite(point.x + point.y + point.z)) return;
            highest = Math.max(highest, point.y);
        }
        Vec3 world = new Vec3(center.x, highest, center.z);
        if (!Double.isFinite(world.x + world.y + world.z) || world.distanceToSqr(maid.position()) > 64) return;
        // 常用人形头部实际宽约 0.32 格，按可见头宽缩放并由客户端统一限幅。
        MoodVisualClient.capture(maid, world, Math.max(.5f, Math.min(1.8f, width / .32f)), backend);
    }
}
