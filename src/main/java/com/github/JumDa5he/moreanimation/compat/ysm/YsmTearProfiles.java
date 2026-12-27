package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.tears.TearProfile;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.Converter;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.tree.RawGeometryTree;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.render.GeoBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 保存可读模型的脸部几何摘要，不加载第二份模型，也不修改原生动画。
 */
public final class YsmTearProfiles {
    private record Entry(String source, Map<String, TearProfile.Bone> bones, TearProfile.Geometry geometry) {
    }

    private record Cached(Object revision, String modelId, TearProfile.Geometry geometry) {
    }

    private static List<Entry> entries;
    private static final Map<Object, Cached> CACHE = new WeakHashMap<>();

    public static void clear() {
        entries = null;
        CACHE.clear();
    }

    private static Vector3f vector(JsonElement e) {
        var a = e.getAsJsonArray();
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
    }

    private static List<Entry> entries() {
        if (entries != null) return entries;
        List<Entry> loaded = new ArrayList<>();
        try (var reader = Minecraft.getInstance().getResourceManager().openAsReader(ModResources.id("tear_profile.json"))) {
            for (var element : JsonParser.parseReader(reader).getAsJsonArray()) {
                var o = element.getAsJsonObject();
                Map<String, TearProfile.Bone> bones = new LinkedHashMap<>();
                for (var item : o.getAsJsonArray("bones")) {
                    var b = item.getAsJsonObject();
                    List<List<Vector3f>> cubes = new ArrayList<>();
                    for (var cube : b.getAsJsonArray("cubes")) {
                        List<Vector3f> corners = new ArrayList<>();
                        for (var p : cube.getAsJsonArray()) corners.add(vector(p));
                        cubes.add(List.copyOf(corners));
                    }
                    String name = b.get("name").getAsString();
                    bones.put(name, new TearProfile.Bone(name, b.get("parent").getAsString(), vector(b.get("pivot")), vector(b.get("rotation")), List.copyOf(cubes)));
                }
                String source = o.get("source").getAsString();
                var geometry = TearProfile.inspectGeometry(source, "ysm", "Head", bones);
                if (geometry.face() != null || geometry.tears() != null)
                    loaded.add(new Entry(source, Map.copyOf(bones), geometry));
            }
        } catch (Exception ex) {
            org.apache.logging.log4j.LogManager.getLogger().warn("流泪脸部几何资料无法读取", ex);
        }
        return entries = List.copyOf(loaded);
    }

    public static TearProfile match(Object runtime, Object revision, String modelId, Map<String, ? extends ILocationBone> actual) {
        return geometry(runtime, revision, modelId, actual).tears();
    }

    public static TearProfile.Geometry geometry(Object runtime, Object revision, String modelId, Map<String, ? extends ILocationBone> actual) {
        Cached cached = CACHE.get(runtime);
        if (cached != null && cached.revision == revision && cached.modelId.equals(modelId)) return cached.geometry;
        var head = actual.get("Head");
        TearProfile bestTears = null;
        TearProfile.Face bestFace = null;
        int tearScore = -1, faceScore = -1;
        if (head != null) for (var entry : entries()) {
            if (!entry.bones.containsKey("Head")) continue;
            Vector3f origin = entry.bones.get("Head").pivot();
            boolean fits = true;
            float scale = 1;
            // 由实际眼部骨骼间距求比例，不把不同身高和等比例脸型当成不同皮肤白名单。
            var eye = entry.bones.values().stream()
                    .filter(b -> TearProfile.relevant(b.name()) && !b.name().equals("Head")
                            && b.pivot().distance(origin) > .1f && actual.containsKey(b.name()))
                    .max(java.util.Comparator.comparingDouble(b -> b.pivot().distanceSquared(origin))).orElse(null);
            if (eye != null) {
                var a = actual.get(eye.name());
                scale = new Vector3f(a.getPivotX() - head.getPivotX(), a.getPivotY() - head.getPivotY(), a.getPivotZ() - head.getPivotZ()).length() / eye.pivot().distance(origin);
            }
            if (!Float.isFinite(scale) || scale < .1f || scale > 10) continue;
            for (var b : entry.bones.values()) {
                var a = actual.get(b.name());
                if (a == null || !(new Vector3f(a.getPivotX() - head.getPivotX(), a.getPivotY() - head.getPivotY(), a.getPivotZ() - head.getPivotZ())
                        .distance(new Vector3f(b.pivot()).sub(origin).mul(scale)) <= .025f * Math.max(1, scale))) {
                    fits = false;
                    break;
                }
            }
            int rank = entry.bones.size() + (entry.source.equals(modelId) ? 10000 : 0);
            // 脸盒降级只能参与附着物选择，不能挤掉原本满足双眼条件的流泪资料。
            if (fits && entry.geometry.tears() != null && rank > tearScore) {
                bestTears = entry.geometry.tears().forBackend("ysm", scale);
                tearScore = rank;
            }
            if (fits && entry.geometry.face() != null && rank > faceScore) {
                bestFace = entry.geometry.face().scaled("ysm", scale);
                faceScore = rank;
            }
        }
        // 陌生的未加密皮肤优先读取其真实几何，与 TLM 使用完全相同的眼部识别器。
        var readable = readable(modelId, actual);
        if (readable != null) {
            if (readable.tears() != null) bestTears = readable.tears();
            if (readable.face() != null) bestFace = readable.face();
        }
        var best = new TearProfile.Geometry(bestTears, bestFace);
        if (CACHE.size() > 128) CACHE.clear();
        CACHE.put(runtime, new Cached(revision, modelId, best));
        return best;
    }

    private static TearProfile.Geometry readable(String modelId, Map<String, ? extends ILocationBone> actual) {
        var mc = Minecraft.getInstance();
        TearProfile.Face firstFace = null;
        for (String category : List.of("custom", "builtin")) {
            try {
                Path root = mc.gameDirectory.toPath().resolve("config/yes_steve_model").resolve(category).toAbsolutePath().normalize();
                Path path = root.resolve(modelId).resolve("models/main.json").normalize();
                if (!path.startsWith(root) || !Files.isRegularFile(path)) continue;
                if (Files.size(path) > 16 * 1024 * 1024) continue;
                try (var input = Files.newInputStream(path)) {
                    var p = read(input, actual);
                    if (p != null) {
                        if (firstFace == null) firstFace = p.face();
                        if (p.tears() != null) return new TearProfile.Geometry(p.tears(), firstFace);
                    }
                }
            } catch (Exception ignored) { /* 加密或未知模型格式继续使用已核对的骨骼校准；不猜位置。 */ }
        }
        try {
            var location = ResourceLocation.tryParse("yes_steve_model:builtin/" + modelId + "/models/main.json");
            if (location != null) {
                var resource = mc.getResourceManager().getResource(location);
                if (resource.isPresent()) try (var in = resource.get().open()) {
                    var p = read(in, actual);
                    if (p != null) {
                        if (firstFace == null) firstFace = p.face();
                        if (p.tears() != null) return new TearProfile.Geometry(p.tears(), firstFace);
                    }
                }
            }
        } catch (Exception ignored) { /* 资源不可读时安全退回骨骼校准。 */ }
        return firstFace == null ? null : new TearProfile.Geometry(null, firstFace);
    }

    private static TearProfile.Geometry read(InputStream input, Map<String, ? extends ILocationBone> actual) throws Exception {
        var geometry = new AnimatedGeoModel(GeoBuilder.getGeoBuilder().constructGeoModel(RawGeometryTree.parseHierarchy(Converter.fromInputStream(input))));
        var result = TearProfile.geckoGeometry(geometry);
        String headName = result.tears() != null ? result.tears().head() : result.face() != null ? result.face().head() : "";
        var head = actual.get(headName);
        var expected = geometry.bones().get(headName);
        if (head == null || expected == null) return null;
        // 磁盘文件必须对应当前实际骨架，不能误读同名的另一份皮肤。
        for (var b : geometry.bones().values())
            if (TearProfile.relevant(b.getName())) {
                var a = actual.get(b.getName());
                if (a == null || !(new Vector3f(a.getPivotX() - head.getPivotX(), a.getPivotY() - head.getPivotY(), a.getPivotZ() - head.getPivotZ())
                        .distance(new Vector3f(b.getPivotX() - expected.getPivotX(), b.getPivotY() - expected.getPivotY(), b.getPivotZ() - expected.getPivotZ())) <= .025f))
                    return null;
            }
        return result.scaled("ysm", 1);
    }
}
