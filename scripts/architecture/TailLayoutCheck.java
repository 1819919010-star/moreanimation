package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.TailGroups.Node;
import com.github.JumDa5he.moreanimation.compat.animation.TailSpringMath;

import java.util.ArrayList;
import java.util.List;

public final class TailLayoutCheck {
    public static void main(String[] args) {
        var nodes = new ArrayList<Node>();
        for (int branch = 0; branch < 9; branch++) {
            String parent = "Body";
            for (int part = 0; part < TailSpringMath.SEGMENTS; part++) {
                int n = branch * TailSpringMath.SEGMENTS + part + 1;
                String name = n == 1 ? "Tail" : "Tail" + n;
                nodes.add(new Node(name, parent, true));
                nodes.add(new Node("YSMGlowTail" + (63 + n), name, false));
                parent = name;
            }
        }
        String invalid = "YSMGlowTail" + "9".repeat(256);
        nodes.add(new Node(invalid, "Tail", true));
        var shortChain = TailGroups.build(List.of(new Node("Tail8", "Body", true), new Node("Tail9", "Tail8", true)));
        check(TailGroups.stepBase(shortChain, "Tail9") == 0, "短尾误套了七节编号");
        var layout = TailGroups.build(nodes);
        check(layout.groups().size() == 9 && layout.bindings().size() == 126, "九尾分组发生串线");
        for (var group : layout.groups()) {
            check(group.chain().size() == TailSpringMath.SEGMENTS, "尾巴长度错误");
            int base = "Tail".equals(group.id()) ? 1 : Integer.parseInt(group.id().substring(4));
            for (String name : group.chain()) {
                check(TailGroups.stepBase(layout, name) == base, "踩尾误选其他分支 " + name);
                int n = name.equals("Tail") ? 1 : Integer.parseInt(name.substring(4));
                String glow = "YSMGlowTail" + (n + 63);
                var binding = layout.bindings().get(name);
                check(binding.tailId().equals(group.id()) && binding.equals(layout.bindings().get(glow)),
                        "发光骨绑定到其他尾巴");
                check(TailGroups.segment(name) == binding.segment() && TailGroups.segment(glow) == binding.segment(),
                        "尾巴段号与姿态不匹配");
            }
        }
        check(TailGroups.segment("body_tail14") == 6 && TailGroups.segment("Tail0") == -1
                && TailGroups.segment(invalid) == -1 && TailGroups.segment(null) == -1, "非标准骨名污染了绑定");
        var fox = TailGroups.build(List.of(new Node("FOX", null, true), new Node("wb", "FOX", true),
                new Node("wb2", "wb", true), new Node("wb3", "Other", true)));
        check(fox.groups().size() == 1 && !fox.bindings().containsKey("wb3"), "非狐狸骨架误识别");
        System.out.println("PASS 九条独立尾链、63 个分段、发光副骨及非标准骨名");
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
