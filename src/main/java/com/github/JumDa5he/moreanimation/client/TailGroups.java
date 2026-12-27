package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.animation.TailSpringMath;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class TailGroups {
    private static final String GLOW_PREFIX = "ysmglowtail";
    private static final int GLOW_OFFSET = 63;

    private TailGroups() {
    }

    /**
     * 普通尾巴和发光副骨共享同一段号。超出整数范围的模型名不参与匹配。
     */
    private static int number(String name, String prefix, int offset) {
        if (!name.startsWith(prefix) || name.length() == prefix.length()) return -1;
        int value = 0;
        for (int i = prefix.length(); i < name.length(); i++) {
            int digit = name.charAt(i) - '0';
            if (digit < 0 || digit > 9 || value > (Integer.MAX_VALUE - digit) / 10) return -1;
            value = value * 10 + digit;
        }
        return value > offset ? value - offset : -1;
    }

    static int segment(String name) {
        if (name == null) return -1;
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.startsWith("body_tail")) lower = lower.substring(5);
        int id = lower.equals("tail") ? 1 : lower.startsWith("tail")
                ? number(lower, "tail", 0) : number(lower, GLOW_PREFIX, GLOW_OFFSET);
        return id > 0 ? (id - 1) % TailSpringMath.SEGMENTS : -1;
    }

    public record Node(String name, String parent, boolean geometry) {
    }

    public record Group(String id, List<String> chain) {
    }

    public record Binding(String tailId, int segment) {
    }

    public record Layout(List<Group> groups, Map<String, Binding> bindings) {
    }

    /** 匹配固定骨名前缀和可选的十进制编号，不给每根骨骼创建正则对象。 */
    public static boolean numbered(String name, String prefix) {
        if (!name.startsWith(prefix)) return false;
        for (int i = prefix.length(); i < name.length(); i++) {
            char digit = name.charAt(i);
            if (digit < '0' || digit > '9') return false;
        }
        return true;
    }

    public static boolean tail(String name, Map<String, Node> nodes) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);

        if (numbered(n, "tail") || numbered(n, "body_tail")) return true;

        if (numbered(n, "wb")) {
            Node b = nodes.get(name);
            Set<String> seen = new HashSet<>();
            while (b != null && seen.add(b.name())) {
                if (b.name().equalsIgnoreCase("FOX")) return true;
                b = nodes.get(b.parent());
            }
        }
        return false;
    }

    /** 只对连续的标准七节尾链使用单尾片段的编号映射，异形和短尾保留自身绑定。 */
    public static int stepBase(Layout layout, String hit) {
        if (layout == null || hit == null) return 0;
        var binding = layout.bindings().get(hit);
        if (binding == null) return 0;
        for (var group : layout.groups()) {
            if (!group.id().equals(binding.tailId()) || group.chain().size() != 7) continue;
            String first = group.chain().getFirst();
            int base = "Tail".equals(first) ? 1 : number(first, "Tail", 0);
            if (base < 1 || base > 57 || (base - 1) % 7 != 0) return 0;
            for (int i = 1; i < 7; i++)
                if (number(group.chain().get(i), "Tail", 0) != base + i) return 0;
            return base;
        }
        return 0;
    }

    public static Layout build(Collection<Node> source) {
        Map<String, Node> nodes = new LinkedHashMap<>();
        for (Node node : source) {
            if (node.name() != null && !node.name().isEmpty()) nodes.put(node.name(), node);
        }
        Set<String> tails = new HashSet<>();
        Map<String, List<String>> children = new HashMap<>();
        for (Node n : nodes.values()) {
            if (!tail(n.name(), nodes)) continue;
            tails.add(n.name());
            children.computeIfAbsent(n.parent(), k -> new ArrayList<>()).add(n.name());
        }
        List<Group> groups = new ArrayList<>();
        Map<String, Binding> bindings = new HashMap<>();
        for (Node n : nodes.values()) {
            if (!tails.contains(n.name())) continue;
            if (tails.contains(n.parent()) && children.getOrDefault(n.parent(), List.of()).size() == 1) continue;

            if (children.getOrDefault(n.name(), List.of()).size() > 1) continue;
            List<String> chain = new ArrayList<>();
            String next = n.name();
            Set<String> visited = new HashSet<>();
            while (next != null && visited.add(next)) {
                chain.add(next);
                List<String> c = children.getOrDefault(next, List.of());
                next = c.size() == 1 ? c.get(0) : null;
            }
            if (chain.stream().noneMatch(b -> nodes.get(b).geometry())) continue;
            String id = n.name();
            groups.add(new Group(id, List.copyOf(chain)));
            for (int i = 0; i < chain.size(); i++)
                bindings.put(chain.get(i), new Binding(id, Math.min(i, TailSpringMath.SEGMENTS - 1)));
        }

        for (Node n : nodes.values()) {
            String lower = n.name().toLowerCase(Locale.ROOT);
            int number = number(lower, GLOW_PREFIX, GLOW_OFFSET);
            if (number < 1) continue;
            Binding original = bindings.get(number == 1 ? "Tail" : "Tail" + number);
            if (original != null) bindings.put(n.name(), original);
        }
        groups.sort(Comparator.comparing(Group::id));
        return new Layout(List.copyOf(groups), Map.copyOf(bindings));
    }
}
