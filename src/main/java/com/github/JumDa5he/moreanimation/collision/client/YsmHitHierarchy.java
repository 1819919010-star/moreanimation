package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.JumDa5he.moreanimation.groom.YsmModelGeometry;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** 只在绑定时读取父链和手足、耳尾的几何，避免逐帧处理模型顶点。 */
final class YsmHitHierarchy {
    record Bone(String parent, float x, float y, float z, boolean hasMesh, PalmGeometry palm,
                FootGeometry shoe, AppendageGeometry appendage) {
    }

    // 原始文件缓存被淘汰后不再持有布局。实例姿态不进入缓存，命中时仍读当前模型。
    private static final Map<YsmModelGeometry, YsmHitHierarchy> FILES = new WeakHashMap<>();
    private final Map<String, Bone> bones;
    private BoneHitRig.Binding[] layout;

    private YsmHitHierarchy(YsmModelGeometry model) {
        bones = describe(model);
    }

    private YsmHitHierarchy(Map<String, Bone> archived) {
        bones = archived;
    }

    /** 腿部和麻袋只需要骨架资料，不触发拾取形状的构建。 */
    static Map<String, Bone> find(String modelId, Object runtime, Map<String, ILocationBone> poses,
                                  Object revision) throws Exception {
        return forModel(modelId, runtime, poses, revision).bones;
    }

    static BoneHitRig.Binding[] bindings(String modelId, Object runtime, Map<String, ILocationBone> poses,
                                         Object revision) throws Exception {
        var hierarchy = forModel(modelId, runtime, poses, revision);
        if (hierarchy.layout == null) hierarchy.layout = BoneHitRig.ysmLayout(hierarchy.bones, poses.keySet());
        return hierarchy.layout;
    }

    private static YsmHitHierarchy forModel(String modelId, Object runtime, Map<String, ILocationBone> poses,
                                             Object revision) throws Exception {
        for (String category : List.of("custom", "builtin")) {
            try {
                var model = YsmModelGeometry.local(category, modelId);
                if (model == null) continue;
                var hierarchy = FILES.computeIfAbsent(model, YsmHitHierarchy::new);
                if (hierarchy.matches(poses)) return hierarchy;
            } catch (Exception ignored) {
                // 文件与实际加载模型不一致时继续核对已有骨架资料。
            }
        }
        var geometry = GroomingYsm.geometry(runtime, modelId, poses, revision);
        if (geometry == null) return new YsmHitHierarchy(Map.of());
        Map<String, Bone> out = new HashMap<>();
        geometry.forEach((name, shape) -> {
            var live = poses.get(name);
            var pivot = shape.pivot();
            out.put(name, new Bone(shape.parent(), pivot.x, pivot.y, pivot.z, !shape.cubes().isEmpty(),
                    PalmGeometry.archived(name, shape), FootGeometry.archived(name, shape),
                    AppendageGeometry.archived(name, shape, live)));
        });
        return new YsmHitHierarchy(out);
    }

    private static Map<String, Bone> describe(YsmModelGeometry model) {
        var bones = new HashMap<String, Bone>();
        for (var bone : model.bones()) {
            var p = bone.getPivot();
            if (p == null || p.length != 3) continue;
            String name = bone.getName(), parent = bone.getParent();
            float x = (float) -p[0], y = (float) p[1], z = (float) p[2];
            var cubes = bone.getCubes();
            bones.put(name, new Bone(parent == null ? "" : parent, x, y, z, cubes != null && cubes.length > 0,
                    PalmGeometry.raw(name, parent, x, y, z, cubes),
                    FootGeometry.raw(name, x, y, z, cubes),
                    AppendageGeometry.raw(name, x, y, z, bone.getRotation(), cubes)));
        }
        return Map.copyOf(bones);
    }

    private boolean matches(Map<String, ILocationBone> poses) {
        if (bones.isEmpty()) return false;
        for (var entry : bones.entrySet()) {
            Bone b = entry.getValue();
            var live = poses.get(entry.getKey());
            if (live == null || !(Math.abs(live.getPivotX() - b.x) <= .035f
                    && Math.abs(live.getPivotY() - b.y) <= .035f
                    && Math.abs(live.getPivotZ() - b.z) <= .035f)) return false;
        }
        return true;
    }

    static void clear() {
        FILES.clear();
    }
}
