package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.HashSet;
import java.util.Set;

/**
 * 先放置无返还权的标记，待入场回调结束并确认原物品已扣除后才允许归还一份。
 */
final class BlanketPlacement {
    private record Reservation(ServerLevel level, BlanketBed bed) {
    }

    private static final Set<Reservation> PENDING = new HashSet<>();

    private BlanketPlacement() {
    }

    static SleepBlanketEntity stage(ServerLevel level, BlanketBed bed, EntityMaid maid, ItemStack stack) {
        if (!eligible(level, bed, maid) || BlanketCarpets.color(stack) == null
                || SleepBlanketInteraction.existing(level, bed)) return null;
        Reservation reservation = new Reservation(level, bed);
        if (!PENDING.add(reservation)) return null;
        SleepBlanketEntity marker = null;
        boolean ready = false;
        try {
            marker = SleepBlankets.TYPE.get().create(level);
            if (marker == null) return null;
            marker.initialize(bed, maid, stack, false);
            if (!level.addFreshEntity(marker) || marker.isRemoved() || level.getEntity(marker.getUUID()) != marker
                    || !marker.blanketVisible() || !eligible(level, bed, maid) || !bed.equals(marker.bed())
                    || !marker.maidId().filter(maid.getUUID()::equals).isPresent()) return null;
            ready = true;
            return marker;
        } catch (RuntimeException error) {
            LogUtils.getLogger().warn("床位 {} 创建被子失败", bed.head(), error);
            return null;
        } finally {
            PENDING.remove(reservation);
            if (!ready && marker != null && !marker.isRemoved()) marker.discard();
        }
    }

    private static boolean eligible(ServerLevel level, BlanketBed bed, EntityMaid maid) {
        return SleepBlanketConfig.ENABLED.get() && maid.level() == level && maid.isAlive() && !maid.isRemoved()
                && level.getEntity(maid.getUUID()) == maid && bed.equals(BlanketBed.resolve(level, bed.head()))
                && bed.contains(maid);
    }
}
