package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.client.retch.RetchMouthGeometry;
import com.github.JumDa5he.moreanimation.client.retch.RetchMouthGeometry.Shape;
import com.github.JumDa5he.moreanimation.client.retch.RetchTuning;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.Converter;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.tree.RawGeometryTree;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.render.GeoBuilder;
import org.joml.Vector3f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class RetchAnchorsCheck {
    private static final Path RESOURCES = Path.of(System.getProperty("moreanimation.project"), "src/main/resources");

    public static void main(String[] args) throws Exception {
        int variants = 0;
        try (var in = Files.newBufferedReader(RESOURCES.resolve("assets/moreanimation/grooming_profiles.json"))) {
            for (var variant : GeometryProfiles.load(in)) {
                var mesh = new HashMap<String, Shape>();
                variant.bones().forEach((id, bone) -> mesh.put(id, new Shape(id, bone.parent(), bone.pivot(), bone.cubes())));
                if (variant.source().equals("wine_fox/17_mini")) {
                    mini(mesh);
                    variants++;
                } else {
                    var profile = RetchMouthGeometry.inspect(mesh);
                    if (profile != null && profile.inverted()) throw new AssertionError("误用迷你嘴型 " + variant.source());
                }
            }
        }
        if (variants != 2) throw new AssertionError("漏检同名迷你款");
        mini(gecko("winefox_mini"));
        standard("winefox", "jingya");
        standard("winefox_nine_tailed", "Mouth_surprise");
        if (RetchTuning.strength(21, 1) != 0 || RetchTuning.strength(22, 1) <= 0
                || RetchTuning.strength(124, 1) <= 0 || RetchTuning.strength(125, 1) != 0
                || RetchTuning.strength(80, 0) != 0 || RetchTuning.strength(80, Float.NaN) != 0)
            throw new AssertionError("闭口或时间窗口判定异常");
        System.out.println("通过原始与九尾嘴型、迷你实体网格、两套同名资料、缺骨错位和开闭窗口");
    }

    private static Map<String, Shape> gecko(String model) throws Exception {
        var dir = RESOURCES.resolve("tlm_custom_pack/touhou_little_maid-1.0.0/assets/mypack/models/entity");
        try (var in = Files.newInputStream(dir.resolve(model + ".json"))) {
            var tree = RawGeometryTree.parseHierarchy(Converter.fromInputStream(in));
            return RetchMouthGeometry.shapes(new AnimatedGeoModel(GeoBuilder.getGeoBuilder().constructGeoModel(tree)));
        }
    }

    private static void standard(String id, String bone) throws Exception {
        var profile = RetchMouthGeometry.inspect(gecko(id));
        if (profile == null || !profile.mouth().equals(bone) || profile.inverted()) throw new AssertionError(id);
    }

    private static void mini(Map<String, Shape> mesh) {
        var profile = RetchMouthGeometry.inspect(mesh);
        if (profile == null || !profile.inverted() || !profile.lip().isFinite() || profile.headBoxes().isEmpty()
                || !profile.chain().getLast().equals("v") || !profile.chain().contains("Head"))
            throw new AssertionError("有效迷你口沿未找到");
        for (String id : List.of("Head", "bq", "zuiba", "daov", "LeftEyelid", "RightEyelid", "v")) {
            var copy = new HashMap<>(mesh);
            copy.remove(id);
            reject(copy, id);
        }
        var copy = new HashMap<>(mesh);
        Shape lip = mesh.get("v");
        copy.put("v", new Shape("v", "Head", lip.pivot(), lip.cubes()));
        reject(copy, "挂错父骨");
        copy.put("v", new Shape("v", "zuiba", new Vector3f(lip.pivot()).add(8, 0, 0), lip.cubes()));
        reject(copy, "同名道具偏离脸部");
        copy.put("v", new Shape("v", "zuiba", lip.pivot(), List.of()));
        reject(copy, "空网格");
    }

    private static void reject(Map<String, Shape> mesh, String reason) {
        if (RetchMouthGeometry.inspect(mesh) != null) throw new AssertionError("错误发射 " + reason);
    }
}
