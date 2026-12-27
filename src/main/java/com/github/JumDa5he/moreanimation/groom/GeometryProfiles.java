package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.groom.GroomingYsm.Shape;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.google.gson.stream.JsonReader;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 同一模型名可同时有不同的版本和几何。按骨名和枢轴校验，匹配后只转换最终选中的一份方块。
 */
final class GeometryProfiles {
    record Variant(String source, Map<String, Shape> bones) {
    }

    private record Match(Variant variant, Vector3f origin, Vector3f anchor, float scale, float error) {
    }

    static List<Variant> load(Reader reader) throws IOException {
        List<Variant> result = new ArrayList<>();
        try (JsonReader in = new JsonReader(reader)) {
            in.beginArray();
            while (in.hasNext()) {
                in.beginObject();
                String source = "";
                Map<String, Shape> bones = new LinkedHashMap<>();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "source" -> source = in.nextString();
                        case "bones" -> {
                            in.beginArray();
                            while (in.hasNext()) {
                                Shape bone = shape(in);
                                if (bones.putIfAbsent(bone.name(), bone) != null) {
                                    throw new IOException("骨名重复 " + bone.name());
                                }
                            }
                            in.endArray();
                        }
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                if (!bones.isEmpty()) result.add(new Variant(source, Map.copyOf(bones)));
            }
            in.endArray();
        }
        return List.copyOf(result);
    }

    private static Shape shape(JsonReader in) throws IOException {
        String name = "", parent = "";
        Vector3f pivot = null;
        List<Vector3f[]> cubes = new ArrayList<>();
        in.beginObject();
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "name" -> name = in.nextString();
                case "parent" -> parent = in.nextString();
                case "pivot" -> pivot = point(in);
                case "cubes" -> {
                    in.beginArray();
                    while (in.hasNext()) {
                        in.beginArray();
                        Vector3f[] corners = new Vector3f[8];
                        for (int i = 0; i < 8; i++) corners[i] = point(in);
                        in.endArray();
                        cubes.add(corners);
                    }
                    in.endArray();
                }
                default -> in.skipValue();
            }
        }
        in.endObject();
        if (name.isBlank() || pivot == null) throw new IOException("模型资料缺少骨名或枢轴");
        return new Shape(name, parent, pivot, List.copyOf(cubes));
    }

    private static Vector3f point(JsonReader in) throws IOException {
        in.beginArray();
        var p = new Vector3f((float) in.nextDouble(), (float) in.nextDouble(), (float) in.nextDouble());
        in.endArray();
        if (!p.isFinite()) throw new IOException("模型坐标无效");
        return p;
    }

    private static Vector3f pivot(ILocationBone bone) {
        return new Vector3f(bone.getPivotX(), bone.getPivotY(), bone.getPivotZ());
    }

    private static final List<String> BODY = List.of("Head", "UpBody", "LeftArm", "RightArm", "LeftLeg", "RightLeg");

    private static Match match(Variant variant, Map<String, ILocationBone> actual, boolean modular) {
        Map<String, Shape> source = variant.bones;
        if (modular) {
            if (!source.keySet().containsAll(BODY)) return null;
        } else if (source.isEmpty() || source.size() > actual.size() || !actual.keySet().containsAll(source.keySet())) {
            return null;
        }
        Shape origin = source.get("Head");
        if (origin == null) origin = source.values().iterator().next();
        Vector3f anchor = pivot(actual.get(origin.name()));
        // 取最长基线计算统一比例，避免两块相邻头饰的微小差值放大误差。
        float length = 2, scale = 1;
        Shape endpoint = null;
        for (var shape : source.values()) {
            // 拼装外观的发饰、衣摆和尾饰可能已替换，只用身体关节量比例。
            if (modular && !BODY.contains(shape.name())) continue;
            float distance = shape.pivot().distance(origin.pivot());
            if (distance > length) {
                length = distance;
                endpoint = shape;
            }
        }
        if (endpoint != null) scale = pivot(actual.get(endpoint.name())).distance(anchor) / length;
        if (!Float.isFinite(scale) || scale < .1f || scale > 10) return null;
        var position = new Vector3f();
        float error = 0;
        Map<String, Shape> matched = modular ? new LinkedHashMap<>() : null;
        for (var shape : source.values()) {
            var bone = actual.get(shape.name());
            float distance = bone == null ? Float.POSITIVE_INFINITY
                    : position.set(shape.pivot()).sub(origin.pivot()).mul(scale).add(anchor)
                    .distance(bone.getPivotX(), bone.getPivotY(), bone.getPivotZ());
            if (!Float.isFinite(distance) || distance > .035f * Math.max(1, scale)) {
                if (!modular || BODY.contains(shape.name())) return null;
                continue;
            }
            if (modular) matched.put(shape.name(), shape);
            error += distance;
        }
        if (modular) {
            // 只复用当前存在且整条父链都对得上的部分，不把原衣饰的子骨挂到身体上。
            matched.values().removeIf(shape -> !completeChain(shape, matched));
            if (!matched.keySet().containsAll(BODY)) return null;
            variant = new Variant(variant.source, Map.copyOf(matched));
        }
        return new Match(variant, origin.pivot(), anchor, scale, error / variant.bones.size());
    }

    private static boolean completeChain(Shape shape, Map<String, Shape> matched) {
        for (int depth = 0; shape != null && depth < 128; depth++) {
            if (shape.parent().isEmpty()) return true;
            shape = matched.get(shape.parent());
        }
        return false;
    }

    static Map<String, Shape> select(List<Variant> profiles, String id, Map<String, ILocationBone> actual) {
        Match best = null;
        for (var variant : profiles) {
            var next = match(variant, actual, false);
            if (next == null) continue;
            if (best == null || better(next, best, id)) best = next;
        }
        // 完整几何始终优先。只在绑定失败时按关节重试，不在动画帧中查找其他模型。
        if (best == null && actual.keySet().containsAll(BODY)) {
            for (var variant : profiles) {
                var next = match(variant, actual, true);
                if (next != null && (best == null || better(next, best, id))) best = next;
            }
        }
        if (best == null) return null;
        if (best.scale == 1 && best.error == 0 && best.origin.equals(best.anchor)) return best.variant.bones;
        Map<String, Shape> result = new LinkedHashMap<>();
        for (var shape : best.variant.bones.values()) {
            List<Vector3f[]> cubes = new ArrayList<>();
            for (var cube : shape.cubes()) {
                Vector3f[] adjusted = new Vector3f[8];
                for (int i = 0; i < 8; i++) {
                    adjusted[i] = new Vector3f(cube[i]).mul(16).sub(best.origin).mul(best.scale).add(best.anchor).div(16);
                }
                cubes.add(adjusted);
            }
            result.put(shape.name(), new Shape(shape.name(), shape.parent(), pivot(actual.get(shape.name())), List.copyOf(cubes)));
        }
        return Map.copyOf(result);
    }

    private static boolean better(Match next, Match best, String id) {
        int coverage = Integer.compare(next.variant.bones.size(), best.variant.bones.size());
        if (coverage != 0) return coverage > 0;
        if (next.error != best.error) return next.error < best.error;
        return next.variant.source.equals(id) && !best.variant.source.equals(id);
    }

    private GeometryProfiles() {
    }
}
