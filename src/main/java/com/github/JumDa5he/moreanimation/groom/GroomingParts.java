package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket.Part;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 同一条尾巴可以有多个表面。每次翻身或旋转后，旧表面索引不能再用于结算。
 */
record GroomingParts(Map<Integer, Part> surfaces, Set<Integer> tails) {
    static final GroomingParts EMPTY = new GroomingParts(Map.of(), Set.of());
    private static final int MAX_TAILS = 32;

    static GroomingParts resolve(List<Part> input) {
        if (input.isEmpty() || input.size() > GroomingPartsPacket.MAX_COUNT) return EMPTY;
        Map<Integer, Part> surfaces = new HashMap<>();
        Map<Integer, String> names = new HashMap<>();
        Map<String, Integer> numbers = new HashMap<>();
        for (Part part : input) {
            String name = part.id();
            if (part.index() < 0 || part.index() >= GroomingPartsPacket.MAX_COUNT
                    || name.endsWith("/") || name.length() > GroomingPartsPacket.MAX_NAME
                    || surfaces.putIfAbsent(part.index(), part) != null) return EMPTY;
            if (part.kind() == GroomingPartsPacket.TAIL) {
                if (!name.startsWith("tail/") || part.tail() < 0 || part.tail() >= GroomingPartsPacket.MAX_COUNT)
                    return EMPTY;
                String oldName = names.putIfAbsent(part.tail(), name);
                Integer oldNumber = numbers.putIfAbsent(name, part.tail());
                if (oldName != null && !oldName.equals(name) || oldNumber != null && oldNumber != part.tail())
                    return EMPTY;
            } else {
                if (part.tail() != -1 || part.kind() == 0 || part.kind() != kind(name)) return EMPTY;
            }
        }
        if (names.size() > MAX_TAILS) return EMPTY;
        return new GroomingParts(Map.copyOf(surfaces), Set.copyOf(names.keySet()));
    }

    static int kind(String name) {
        if (name.startsWith("tail/")) return GroomingPartsPacket.TAIL;
        if (name.startsWith("hair/") || name.startsWith("scalp/")) return GroomingPartsPacket.HAIR;
        if (name.startsWith("ear/")) return GroomingPartsPacket.EAR;
        return 0;
    }
}
