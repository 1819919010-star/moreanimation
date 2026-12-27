package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.FaceHitProjection;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 在真实骨架上找眼睛与耳根，避免每帧重新遍历全部骨骼和匹配名称。
 */
record YsmFaceLayout(Map<String, Object> named, Map<String, Object> selected) {
    private static final Map<String, List<String>> ALIASES = Map.of(
            "head", List.of("head", "mhead", "allhead"),
            "leftEye", List.of("lefteyelidbase", "lefteyesbase", "lefteyepublic", "lefteye", "eyeleft", "leye"),
            "rightEye", List.of("righteyelidbase", "righteyesbase", "righteyepublic", "righteye", "eyeright", "reye"),
            "leftEar", List.of("leftear", "earleft", "lear"),
            "rightEar", List.of("rightear", "earright", "rear"));

    static YsmFaceLayout resolve(YsmSkeleton skeleton, Object runtime) {
        Map<String, Object> named = new HashMap<>();
        skeleton.named.forEach((name, bone) -> named.putIfAbsent(FaceHitProjection.normalized(name), bone));
        Map<String, Object> selected = new LinkedHashMap<>();
        ALIASES.forEach((role, aliases) -> {
            for (String key : aliases) {
                if (named.containsKey(key)) {
                    selected.put(role, named.get(key));
                    break;
                }
            }
        });

        var parts = skeleton.ears(runtime);
        for (int side : new int[]{-1, 1}) {
            String preferred = null;
            for (var entry : parts.entrySet()) {
                var part = entry.getValue();
                if (part.side() != side || part.segment() != 0) continue;
                String name = entry.getKey();
                if (preferred == null || score(name) < score(preferred)) preferred = name;
            }
            String alias = side < 0 ? "Left_ear" : "Right_ear";
            if (preferred == null && skeleton.named.containsKey(alias)) preferred = alias;
            if (preferred != null) selected.put(side < 0 ? "leftEar" : "rightEar", skeleton.named.get(preferred));
        }
        return new YsmFaceLayout(Map.copyOf(named), Map.copyOf(selected));
    }

    private static int score(String name) {
        return (name.contains("_") ? 0 : 32) + name.length();
    }
}
