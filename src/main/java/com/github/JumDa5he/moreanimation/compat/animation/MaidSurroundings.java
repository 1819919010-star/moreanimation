package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.tartaricacid.touhoulittlemaid.entity.item.EntityTombstone;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SweetBerryBushBlock;

/**
 * 仅由服务端调用。把范围查询分散到不同刻，碰撞、呼吸和水面判断仍逐刻执行。
 */
final class MaidSurroundings {
    private long nextCake, nextBerries, nextHook, nextTombstone, nextFood;
    private long tombstoneCooldown, lipsCooldown, watchedSince = -1, waterExit = -1;
    private int snowTicks;
    private boolean wet, cake, berries, hooked;

    void tick(EntityMaid maid) {
        long now = maid.level().getGameTime();
        if (maid.isInWaterOrBubble()) {
            wet = true;
            waterExit = -1;
        } else if (wet) {
            if (waterExit < 0) waterExit = now;
            if (now - waterExit >= 40 && MaidAnimationData.start(maid, "water_shake",
                    ActionCatalog.duration("water_shake"), MaidAnimationData.PRIORITY_WATER_SHAKE, false)) {
                wet = false;
                waterExit = -1;
            }
        }
        if (MaidAnimationData.isActive(maid)) {
            watchedSince = -1;
            return;
        }
        if (now >= tombstoneCooldown && now >= nextTombstone) {
            nextTombstone = next(maid, now, 10);
            var stones = maid.level().getEntitiesOfClass(EntityTombstone.class, maid.getBoundingBox().inflate(8));
            if (!stones.isEmpty() && MaidAnimationData.start(maid, "watchtombstone", ActionCatalog.duration("watchtombstone"),
                    MaidAnimationData.PRIORITY_RANDOM, false)) {
                tombstoneCooldown = now + 1200;
                face(maid, stones.get(0));
                return;
            }
        }
        if (now < lipsCooldown || now < nextFood) return;
        nextFood = next(maid, now, 4);
        if (!watchedWithFood(maid)) {
            watchedSince = -1;
        } else if (watchedSince < 0) {
            watchedSince = now;
        } else if (now - watchedSince >= 60 && MaidAnimationData.start(maid, "lips", 20,
                MaidAnimationData.PRIORITY_RANDOM, false)) {
            watchedSince = -1;
            lipsCooldown = now + 600;
        }
    }

    private static long next(EntityMaid maid, long now, int interval) {
        return now + interval - Math.floorMod(now + maid.getId(), interval);
    }

    private static boolean watchedWithFood(EntityMaid maid) {
        for (Player player : maid.level().players()) {
            if (player.getMainHandItem().getFoodProperties(player) == null || player.distanceToSqr(maid) > 121)
                continue;
            var delta = maid.getEyePosition().subtract(player.getEyePosition());
            if (delta.lengthSqr() <= 100 && player.getViewVector(1.0F).dot(delta.normalize()) > .95) return true;
        }
        return false;
    }

    boolean snow(EntityMaid maid) {
        BlockPos feet = maid.blockPosition();
        boolean cold = maid.level().getBlockState(feet).is(Blocks.POWDER_SNOW)
                || maid.level().getBlockState(feet.below()).is(Blocks.POWDER_SNOW);
        snowTicks = cold ? Math.min(100, snowTicks + 1) : 0;
        return snowTicks == 100;
    }

    boolean hooked(EntityMaid maid) {
        long now = maid.level().getGameTime();
        if (now >= nextHook) {
            nextHook = next(maid, now, 3);
            hooked = !maid.level().getEntitiesOfClass(FishingHook.class, maid.getBoundingBox().inflate(16),
                    hook -> hook.getHookedIn() == maid).isEmpty();
        }
        return hooked;
    }

    boolean cake(EntityMaid maid) {
        long now = maid.level().getGameTime();
        if (now >= nextCake) {
            nextCake = next(maid, now, 20);
            cake = false;
            var pos = maid.blockPosition();
            for (BlockPos p : BlockPos.betweenClosed(pos.offset(-2, -2, -2), pos.offset(2, 2, 2))) {
                if (maid.level().isLoaded(p) && maid.level().getBlockState(p).is(Blocks.CAKE)) {
                    cake = true;
                    break;
                }
            }
        }
        return cake;
    }

    boolean berries(EntityMaid maid) {
        long now = maid.level().getGameTime();
        if (now < nextBerries) return berries;
        nextBerries = next(maid, now, 5);
        var pos = maid.blockPosition();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (x == 0 && z == 0) continue;
                var point = pos.offset(x, 0, z);
                if (!maid.level().isLoaded(point)
                        || !(maid.level().getBlockState(point).getBlock() instanceof SweetBerryBushBlock)) {
                    berries = false;
                    return false;
                }
            }
        }
        berries = true;
        return true;
    }

    static void face(EntityMaid maid, Entity target) {
        float yaw = (float) Math.toDegrees(Math.atan2(target.getZ() - maid.getZ(), target.getX() - maid.getX())) - 90;
        maid.setYRot(yaw);
        maid.yHeadRot = yaw;
    }
}
