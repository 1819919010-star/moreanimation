package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.compat.network.GroomingPacket;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 等候梳毛的女仆可以有多位，只有真正进入梳毛流程的会话占用玩家。
 */
final class GroomingView {
    private static final Map<UUID, GroomingPacket> MAIDS = new HashMap<>();
    private static final Map<UUID, GroomingPacket> PLAYERS = new HashMap<>();
    static final Map<UUID, GroomingPacket> VIEW = Collections.unmodifiableMap(MAIDS);

    private GroomingView() {
    }

    static void put(GroomingPacket packet) {
        var old = MAIDS.put(packet.maid(), packet);
        if (old != null) PLAYERS.remove(old.player(), old);
        if (packet.phase() != GroomingSession.WAITING) PLAYERS.put(packet.player(), packet);
    }

    static GroomingPacket own(UUID id) {
        return PLAYERS.get(id);
    }

    static void remove(GroomingPacket packet) {
        MAIDS.remove(packet.maid(), packet);
        PLAYERS.remove(packet.player(), packet);
    }

    static void clear() {
        MAIDS.clear();
        PLAYERS.clear();
    }
}
