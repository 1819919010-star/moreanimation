package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket.Part;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.UUID;

/**
 * 模型刚进入梳毛姿态时，首帧可见的表面可能不完整。
 * 同一姿态只补发新出现的索引，切换会话或姿态时重新登记。
 */
final class GroomingManifest {
    // 每个名称最多 128 个字符。按 UTF-8 最坏长度控制单次上行大小。
    static final int BATCH_SIZE = 80;
    private final BitSet announced = new BitSet(GroomingPartsPacket.MAX_COUNT);
    private UUID session;
    private int revision;

    List<Part> next(UUID current, int version, List<GroomingClient.Surface> surfaces) {
        if (!current.equals(session) || version != revision) {
            announced.clear();
            session = current;
            revision = version;
        }
        List<Part> batch = null;
        for (var surface : surfaces) {
            int index = surface.index();
            if (index < 0 || index >= GroomingPartsPacket.MAX_COUNT || announced.get(index)) continue;
            String name = surface.part();
            int kind = GroomingParts.kind(name);
            if (kind == 0 || name.length() > GroomingPartsPacket.MAX_NAME || name.endsWith("/")) continue;
            if (batch == null) batch = new ArrayList<>();
            batch.add(new Part(index, kind, surface.tail(), name));
            announced.set(index);
            if (batch.size() == BATCH_SIZE) break;
        }
        return batch == null ? List.of() : batch;
    }
}
