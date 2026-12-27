package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.groom.GroomingGeometry.Bone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 一次梳毛会话的静态骨架索引。只保存名称、父子关系和局部枢轴。
 * 模型显隐、旋转、缩放、世界坐标和用于还原的骨骼对象只在本次绘制内使用。
 */
final class GroomingRig {
    private static final Pattern SEPARATORS = Pattern.compile("[^a-z0-9]");
    private static final Pattern EAR = Pattern.compile("(?:(?:left|right|l|r)?ear|ear(?:left|right|l|r))[0-9]*");
    private static final Pattern EXTRA_TAIL = Pattern.compile("(?:tail|bodytail|shippo)[a-z0-9]+");
    private static final Pattern NUMBERED_TAIL = Pattern.compile("(?:tail|bodytail)[0-9]*");

    record Part(String id, String driver, TailGroups.Binding binding) {
        boolean movable() {
            return binding == null || binding.segment() > 0;
        }
    }

    private record Node(String name, String parent, String key, boolean geometry, float x, float y, float z) {
        static Node capture(Bone bone) {
            var pose = bone.pose();
            return new Node(bone.name(), bone.parent(), normal(bone.name()), bone.hasGeometry(),
                    pose.getPivotX(), pose.getPivotY(), pose.getPivotZ());
        }

        boolean matches(Bone bone) {
            if (!Objects.equals(parent, bone.parent()) || geometry != bone.hasGeometry()) return false;
            var pose = bone.pose();
            return pose.getPivotX() == x && pose.getPivotY() == y && pose.getPivotZ() == z;
        }

        boolean distinctPivot(Node other) {
            float dx = x - other.x, dy = y - other.y, dz = z - other.z;
            return dx * dx + dy * dy + dz * dz > 1;
        }
    }

    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final Map<String, TailGroups.Group> chains = new HashMap<>();
    final Map<String, Integer> indices;
    final Map<String, Part> parts;
    final TailGroups.Layout tails;
    final String upper;
    final String head;
    final String fox;

    GroomingRig(Map<String, Bone> bones) {
        var sorted = new ArrayList<>(bones.keySet());
        Collections.sort(sorted);
        Map<String, Integer> numbers = new HashMap<>();
        for (String name : sorted) {
            numbers.put(name, numbers.size());
            nodes.put(name, Node.capture(bones.get(name)));
        }
        indices = Map.copyOf(numbers);
        upper = find("upperbody", "upbody", "body", "torso", "chest", "spine");
        head = find("head", "mhead", "allhead");
        fox = find("fox");
        tails = tails();
        for (var group : tails.groups()) chains.put(group.id(), group);
        Map<String, Part> entries = new LinkedHashMap<>();
        if (head != null) {
            for (var node : nodes.values()) {
                var part = classify(node);
                if (part != null) entries.put(node.name, part);
            }
        }
        parts = Collections.unmodifiableMap(entries);
    }

    boolean matches(Map<String, Bone> bones) {
        if (nodes.size() != bones.size()) return false;
        for (var bone : bones.values()) {
            var node = nodes.get(bone.name());
            if (node == null || !node.matches(bone)) return false;
        }
        return true;
    }

    boolean glow(String name) {
        return nodes.get(name).key.startsWith("ysmglow");
    }

    TailGroups.Group chain(String name) {
        return chains.get(name);
    }

    static String normal(String name) {
        return SEPARATORS.matcher(name.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    private String find(String... aliases) {
        for (String alias : aliases) {
            for (var node : nodes.values()) if (node.key.equals(alias)) return node.name;
        }
        return null;
    }

    private TailGroups.Layout tails() {
        Map<String, String> aliases = new HashMap<>();
        Map<String, String> originals = new HashMap<>();
        int serial = 10000;
        for (var node : nodes.values()) {
            String alias = node.name;
            if (!NUMBERED_TAIL.matcher(node.key).matches() && EXTRA_TAIL.matcher(node.key).matches()) {
                do {
                    alias = "Tail" + serial++;
                } while (nodes.containsKey(alias));
            }
            aliases.put(node.name, alias);
            originals.put(alias, node.name);
        }
        var input = new ArrayList<TailGroups.Node>();
        for (var node : nodes.values()) {
            input.add(new TailGroups.Node(aliases.get(node.name), aliases.getOrDefault(node.parent, node.parent), node.geometry));
        }
        List<TailGroups.Group> groups = new ArrayList<>();
        Map<String, TailGroups.Binding> bindings = new HashMap<>();
        for (var group : TailGroups.build(input).groups()) {
            String id = originals.get(group.id());
            var chain = group.chain().stream().map(originals::get).toList();
            groups.add(new TailGroups.Group(id, chain));
            for (int i = 0; i < chain.size(); i++) bindings.put(chain.get(i), new TailGroups.Binding(id, i));
        }
        return new TailGroups.Layout(List.copyOf(groups), Map.copyOf(bindings));
    }

    private Part classify(Node node) {
        Set<String> visited = new HashSet<>();
        for (Node parent = node; parent != null && visited.add(parent.name); parent = nodes.get(parent.parent)) {
            var binding = tails.bindings().get(parent.name);
            if (binding == null) continue;
            String id = binding.tailId();
            if (chain(id).chain().size() == 1) binding = new TailGroups.Binding(id, 1);
            return new Part("tail/" + id, parent.name, binding);
        }
        Node ear = ear(node);
        if (ear != null) return new Part("ear/" + ear.name, ear.name, null);
        Node hair = hair(node);
        if (hair != null) {
            // 分段发束独立弯曲，整块头发跟随头部。
            var parent = nodes.get(hair.parent);
            boolean segmented = parent != null && parent.geometry && hair.geometry && !parent.key.equals("hair")
                    && hair(parent) != null && parent.distinctPivot(hair);
            String driver = segmented ? hair.name : head;
            return new Part("hair/" + driver, driver, null);
        }
        return node.name.equals(head) ? new Part("scalp/" + head, head, null) : null;
    }

    private Node hair(Node node) {
        Set<String> visited = new HashSet<>();
        Node child = node;
        while (node != null && visited.add(node.name)) {
            String key = node.key;
            if (key.contains("hair") || key.contains("bang") || key.contains("fringe") || key.contains("ponytail")) {
                return child;
            }
            child = node;
            node = nodes.get(node.parent);
        }
        return null;
    }

    private Node ear(Node node) {
        Set<String> visited = new HashSet<>();
        Node child = node, result = null;
        while (node != null && visited.add(node.name)) {
            String key = node.key;
            if (key.equals("ear") || key.equals("ears")) return child == node ? null : child;
            if (EAR.matcher(key).matches() || key.contains("kemomimi")) result = node;
            child = node;
            node = nodes.get(node.parent);
        }
        return result;
    }
}
