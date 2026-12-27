package com.github.JumDa5he.moreanimation.core;

import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 客户端与服务端都只查询已加载区块，不为碰撞效果或寻找掉落点加载新区块。
 */
public final class LoadedChunks {
    private LoadedChunks() {
    }

    public static boolean contains(Level level, Vec3 point) {
        return level.getChunkSource().hasChunk(SectionPos.posToSectionCoord(point.x), SectionPos.posToSectionCoord(point.z));
    }

    public static boolean covers(Level level, AABB bounds) {
        if (bounds.maxY < level.getMinBuildHeight() || bounds.minY >= level.getMaxBuildHeight()) return false;
        int minX = SectionPos.posToSectionCoord(bounds.minX);
        int maxX = SectionPos.posToSectionCoord(bounds.maxX);
        int minZ = SectionPos.posToSectionCoord(bounds.minZ);
        int maxZ = SectionPos.posToSectionCoord(bounds.maxZ);
        var chunks = level.getChunkSource();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!chunks.hasChunk(x, z)) return false;
            }
        }
        return true;
    }
}
