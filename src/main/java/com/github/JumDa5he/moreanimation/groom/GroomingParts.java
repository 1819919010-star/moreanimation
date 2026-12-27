package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket.Part;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket;

import java.util.ArrayList;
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

    /**
     * 同批次追加只能使用新索引，不能改写已登记的尾链或把已有刷点移到另一部位。
     */
    GroomingParts extend(List<Part> additions) {
        if (additions.isEmpty() || surfaces.size() + additions.size() > GroomingPartsPacket.MAX_COUNT) return this;
        if (surfaces.isEmpty()) return resolve(additions);
        for (var part : additions) if (surfaces.containsKey(part.index())) return this;

        var combined = new ArrayList<>(surfaces.values());
        combined.addAll(additions);
        var next = resolve(combined);
        return next == EMPTY ? this : next;
    }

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
