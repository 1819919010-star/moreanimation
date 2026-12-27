package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 神龛只在对应的祈祷片段播放时控制朝向。动作被替换后不再冻结女仆。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class PrayEvent {
    private record Prayer(BlockPos position, long started) {
    }

    private static final Map<EntityMaid, Prayer> ACTIVE = new WeakHashMap<>();
    private static final String READY = "moreanimation_pray_ready";
    private static final ResourceLocation SHRINE = ResourceLocation.tryParse("touhou_little_maid:shrine");

    private PrayEvent() {
    }

    public static boolean controls(EntityMaid maid) {
        return MaidAnimationData.isActive(maid, "pray");
    }

    static void tick(EntityMaid maid, long now) {
        Prayer prayer = ACTIVE.get(maid);
        if (prayer != null) {
            if (!controls(maid) || !maid.isAlive() || MaidAnimationData.activeStart(maid) != prayer.started()) {
                ACTIVE.remove(maid);
                maid.getPersistentData().putLong(READY, now + 600);
                return;
            }
            face(maid, prayer.position());
            return;
        }
        if (!maid.isAlive() || (now + maid.getId()) % 5 != 0 || maid.isSleeping()
                || InteractionAnimationGuard.protectedMaid(maid) || MaidInteractionEvent.isMovementControlled(maid)
                || maid.getPersistentData().getLong(READY) > now || MaidAnimationData.locksMovement(maid)) return;
        Block shrine = BuiltInRegistries.BLOCK.get(SHRINE);
        if (shrine == null || shrine == Blocks.AIR) return;
        BlockPos center = maid.blockPosition();
        for (var pos : BlockPos.betweenClosed(center.offset(-2, -2, -2), center.offset(2, 2, 2))) {
            if (!maid.level().isLoaded(pos) || !maid.level().getBlockState(pos).is(shrine)) continue;
            if (MaidAnimationData.requestBody(maid, "pray", MaidAnimationData.duration("pray"),
                    MaidAnimationData.PRIORITY_INTERACTION, true)) {
                ACTIVE.put(maid, new Prayer(pos.immutable(), now));
                MaidAnimationData.freeze(maid);
                face(maid, pos);
            }
            break;
        }
    }

    private static void face(EntityMaid maid, BlockPos pos) {
        double dx = pos.getX() + .5 - maid.getX();
        double dz = pos.getZ() + .5 - maid.getZ();
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        maid.setYRot(yaw);
        maid.setYHeadRot(yaw);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid && ACTIVE.remove(maid) != null) {
            maid.getPersistentData().putLong(READY, event.getLevel().getGameTime() + 600);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        ACTIVE.clear();
    }
}
