package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.retch.GeckoRetchAnchors;
import com.github.JumDa5he.moreanimation.client.retch.RetchClient;
import com.github.JumDa5he.moreanimation.client.retch.RetchMouthGeometry;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.Converter;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.tree.RawGeometryTree;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.render.GeoBuilder;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 只读 YSM 当前嘴部姿态，复用已核对的几何入口，不改变 prepare/capture/finish 顺序。
 */
public final class YsmRetchAnchors {
    private static Method entity, model, bones, name, locate, hidden, childrenHidden;
    private static boolean unavailable;
    private static List<Map<String, RetchMouthGeometry.Shape>> calibrations;

    private record Node(String name, Object key, Object raw, ILocationBone pose) {
    }

    private record Layout(Object source, int count, String modelId, Object revision,
                          RetchMouthGeometry.Profile profile, List<Node> chain) {
    }

    private static final Map<Object, Layout> CACHE = new WeakHashMap<>();
    private static final PoseStack WORK = new PoseStack();
    private static final Matrix4f HEAD = new Matrix4f();

    private YsmRetchAnchors() {
    }

    public static void clear() {
        CACHE.clear();
        calibrations = null;
        unavailable = false;
    }

    private static void initialize() throws ReflectiveOperationException {
        if (entity != null) return;
        var access = YsmAccess.require();
        model = access.model;
        bones = access.bones;
        name = access.name;
        hidden = access.hidden;
        childrenHidden = access.childrenHidden;
        locate = access.locate;
        entity = access.entity;
    }

    public static void capture(Object animatable, Object texture, PoseStack rendered, MultiBufferSource buffers, int light) {
        if (unavailable) return;
        EntityMaid maid = null;
        try {
            initialize();
            if (!(entity.invoke(animatable) instanceof EntityMaid actual) || !actual.isYsmModel()
                    || !RetchClient.accepts(actual, buffers)) return;
            maid = actual;
            Object runtime = model.invoke(animatable);
            if (runtime == null) {
                RetchClient.invalidate(maid, "ysm");
                return;
            }
            Map<?, ?> source = (Map<?, ?>) bones.invoke(runtime);
            Layout layout = layout(runtime, source, maid.getYsmModelId());
            var profile = layout.profile();
            if (profile == null) {
                RetchClient.invalidate(maid, "ysm");
                return;
            }
            WORK.last().pose().set(rendered.last().pose());
            WORK.last().normal().set(rendered.last().normal());
            boolean headSeen = false;
            for (Node node : layout.chain()) {
                ILocationBone pose = node.pose();
                if (!GeckoRetchAnchors.positive(pose.getScaleX(), pose.getScaleY(), pose.getScaleZ())
                        || !node.name().equals(profile.mouth()) && (Boolean) childrenHidden.invoke(node.raw())
                        || (node.name().equals(profile.head()) || node.name().equals(profile.mouth())) && (Boolean) hidden.invoke(node.raw())) {
                    RetchClient.invalidate(maid, "ysm");
                    return;
                }
                RenderUtils.prepMatrixForBone(WORK, pose);
                if (node.name().equals(profile.head())) {
                    HEAD.set(WORK.last().pose());
                    headSeen = true;
                }
            }
            ILocationBone mouth = layout.chain().get(layout.chain().size() - 1).pose();
            float opening = Mth.clamp(mouth.getScaleY() / 1.02f, 0, 1);
            var point = RetchMouthGeometry.mouthWorld(profile, WORK.last().pose());
            if (!headSeen || point == null || opening <= .02f || RetchMouthGeometry.headBlocks(profile, HEAD, point)) {
                RetchClient.invalidate(maid, "ysm");
                return;
            }
            RetchClient.capture(maid, "ysm", runtime, layout.revision(), texture, point,
                    RetchMouthGeometry.mouthSide(WORK.last().pose()), opening, light);
        } catch (ReflectiveOperationException | LinkageError error) {
            unavailable = true;
            if (maid != null) RetchClient.invalidate(maid, "ysm");
            org.apache.logging.log4j.LogManager.getLogger().warn("YSM 嘴部采样暂不可用，原动画与流泪保持运行", error);
        } catch (Exception error) {
            unavailable = true;
            if (maid != null) RetchClient.invalidate(maid, "ysm");
            org.apache.logging.log4j.LogManager.getLogger().warn("YSM 嘴部几何无法确认，本次停止呕吐发射", error);
        }
    }

    private static Layout layout(Object runtime, Map<?, ?> source, String modelId) throws Exception {
        Layout cached = CACHE.get(runtime);
        if (cached != null && cached.source() == source && cached.count() == source.size() && cached.modelId().equals(modelId)) {
            boolean valid = true;
            for (Node node : cached.chain())
                if (source.get(node.key()) != node.raw()) {
                    valid = false;
                    break;
                }
            if (valid) return cached;
        }
        Map<String, Node> actual = new HashMap<>();
        Map<String, ILocationBone> poses = new HashMap<>();
        if (source.size() <= 8192) for (var entry : source.entrySet()) {
            Object raw = entry.getValue();
            String id = (String) name.invoke(raw);
            ILocationBone pose = (ILocationBone) locate.invoke(raw);
            actual.put(id, new Node(id, entry.getKey(), raw, pose));
            poses.put(id, pose);
        }
        Object revision = actual.containsKey("Head") ? actual.get("Head").raw() : source;
        Map<String, RetchMouthGeometry.Shape> geometry = new HashMap<>();
        // 可读模型沿用既有几何读取与骨架校验，不建立第二份 YSM 模型解析器。
        var existing = GroomingYsm.geometry(runtime, modelId, poses, revision);
        if (existing != null) for (var shape : existing.values())
            geometry.put(shape.name(), new RetchMouthGeometry.Shape(shape.name(), shape.parent(), new Vector3f(shape.pivot()), shape.cubes()));
        var profile = RetchMouthGeometry.inspect(geometry);
        if (profile == null) for (var known : calibrations()) {
            var fitted = fit(known, poses);
            if (fitted != null) {
                profile = RetchMouthGeometry.inspect(fitted);
                if (profile != null) break;
            }
        }
        List<Node> chain = new ArrayList<>();
        if (profile != null) for (String id : profile.chain()) {
            Node node = actual.get(id);
            if (node == null) {
                profile = null;
                chain.clear();
                break;
            }
            chain.add(node);
        }
        // 即使没有匹配口型也保留头节点用于检测模型修订，未知模型不会每帧重复读取资源。
        if (profile == null && actual.containsKey("Head")) chain.add(actual.get("Head"));
        cached = new Layout(source, source.size(), modelId, revision, profile, List.copyOf(chain));
        if (CACHE.size() >= 128) CACHE.clear();
        CACHE.put(runtime, cached);
        return cached;
    }

    private static List<Map<String, RetchMouthGeometry.Shape>> calibrations() throws Exception {
        if (calibrations != null) return calibrations;
        List<Map<String, RetchMouthGeometry.Shape>> result = new ArrayList<>();
        // 仅对已附带真实网格的酒狐骨架提供受限后备；名字相似或只有 Head 的未知模型不匹配。
        for (String model : List.of("winefox", "winefox_nine_tailed", "winefox_elf", "winefox_astronaut")) {
            String path = "/tlm_custom_pack/touhou_little_maid-1.0.0/assets/mypack/models/entity/" + model + ".json";
            try (var input = YsmRetchAnchors.class.getResourceAsStream(path)) {
                if (input == null) continue;
                var baked = new AnimatedGeoModel(GeoBuilder.getGeoBuilder().constructGeoModel(RawGeometryTree.parseHierarchy(Converter.fromInputStream(input))));
                var shapes = RetchMouthGeometry.shapes(baked);
                if (RetchMouthGeometry.inspect(shapes) != null) result.add(shapes);
            }
        }
        return calibrations = List.copyOf(result);
    }

    private static Map<String, RetchMouthGeometry.Shape> fit(Map<String, RetchMouthGeometry.Shape> known,
                                                             Map<String, ILocationBone> actual) {
        var profile = RetchMouthGeometry.inspect(known);
        if (profile == null || !actual.containsKey(profile.head()) || !actual.containsKey(profile.mouth())) return null;
        var left = known.get("LeftEyelidBase");
        var right = known.get("RightEyelidBase");
        var actualLeft = actual.get("LeftEyelidBase");
        var actualRight = actual.get("RightEyelidBase");
        if (left == null || right == null || actualLeft == null || actualRight == null) return null;
        float span = left.pivot().distance(right.pivot());
        float scale = pivot(actualLeft).distance(pivot(actualRight)) / span;
        if (!Float.isFinite(scale) || scale < .1f || scale > 10) return null;
        Vector3f origin = known.get(profile.head()).pivot(), target = pivot(actual.get(profile.head()));
        Set<String> verify = new HashSet<>(profile.chain());
        verify.add("LeftEyelidBase");
        verify.add("RightEyelidBase");
        for (String id : verify) {
            var expected = known.get(id);
            var pose = actual.get(id);
            if (expected == null || pose == null || new Vector3f(expected.pivot()).sub(origin).mul(scale).add(target)
                    .distance(pivot(pose)) > .025f * Math.max(1, scale)) return null;
        }
        Map<String, RetchMouthGeometry.Shape> adjusted = new HashMap<>();
        for (String id : verify) {
            var shape = known.get(id);
            List<Vector3f[]> cubes = new ArrayList<>();
            for (Vector3f[] cube : shape.cubes()) {
                Vector3f[] points = new Vector3f[cube.length];
                for (int i = 0; i < cube.length; i++)
                    points[i] = new Vector3f(cube[i]).mul(16).sub(origin).mul(scale).add(target).div(16);
                cubes.add(points);
            }
            adjusted.put(id, new RetchMouthGeometry.Shape(id, shape.parent(), pivot(actual.get(id)), List.copyOf(cubes)));
        }
        return adjusted;
    }

    private static Vector3f pivot(ILocationBone bone) {
        return new Vector3f(bone.getPivotX(), bone.getPivotY(), bone.getPivotZ());
    }
}
