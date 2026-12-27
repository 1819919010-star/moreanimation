package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.collision.AppendageNames;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 耳段由头部分支里的实际父子关系决定。带数字的耳根和另一形态的耳朵不能当成同一条链。
 */
public final class EarTopology {
    private static final Set<String> HEAD = Set.of("head", "mhead", "allhead", "head2");

    public record Part(int side, float segment, boolean segmented) {
    }

    public static Map<String, Part> resolve(Map<String, String> parents) {
        Map<String, Integer> sides = new HashMap<>();
        for (var name : parents.keySet()) {
            int side = AppendageNames.earSide(name);
            if (side != 0) sides.put(name, side);
        }
        Map<String, String> roots = new HashMap<>();
        Map<String, Integer> depths = new HashMap<>(), longest = new HashMap<>();
        for (var entry : sides.entrySet()) {
            String name = entry.getKey(), root = name, current = parents.get(name);
            int depth = 0;
            boolean head = false, excluded = false;
            for (int i = 0; i < 64 && current != null && !current.isEmpty(); i++, current = parents.get(current)) {
                if ("FOX".equalsIgnoreCase(current) || "SMAllfox".equalsIgnoreCase(current)) excluded = true;
                if (HEAD.contains(current.toLowerCase(Locale.ROOT))) head = true;
                if (entry.getValue().equals(sides.get(current))) {
                    root = current;
                    depth++;
                }
            }
            if (!head || excluded || depth >= 64) continue;
            depths.put(name, depth);
            roots.put(name, root);
            longest.merge(root, depth, Math::max);
        }
        Map<String, Part> parts = new LinkedHashMap<>();
        for (String name : parents.keySet()) {
            String root = roots.get(name);
            if (root == null) continue;
            int links = longest.get(root);
            float segment = links == 0 ? 0 : (float) depths.get(name) / links;
            parts.put(name, new Part(sides.get(name), segment, links > 0));
        }
        return Map.copyOf(parts);
    }

    private EarTopology() {
    }
}
