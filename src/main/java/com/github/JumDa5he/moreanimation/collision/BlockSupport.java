package com.github.JumDa5he.moreanimation.collision;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/**
 * 按实际脚底范围与方块碰撞形状判断支撑。不同交互保留各自允许的落差。
 */
public final class BlockSupport {
    private BlockSupport() {
    }

    public static boolean below(Entity entity, AABB bounds, double depth) {
        var feet = new AABB(bounds.minX, bounds.minY - depth, bounds.minZ, bounds.maxX, bounds.minY, bounds.maxZ);
        return entity.level().getBlockCollisions(entity, feet).iterator().hasNext();
    }
}
