package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 第三次成功拉尾直接进入清尾，拒绝请求不计数，不施加位移。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class TailPullEvent {
    private record Counter(long ready, int count) {
    }

    private static final Map<EntityMaid, Counter> COUNTERS = new WeakHashMap<>();

    private TailPullEvent() {
    }

    public static void triggerTailPull(ServerPlayer player, EntityMaid maid) {
        if (!QuickPull.allowed(player, maid)) return;
        long now = maid.level().getGameTime();
        Counter state = COUNTERS.get(maid);
        if (state != null && state.ready() > now) return;
        int count = state == null ? 1 : state.count() + 1;
        boolean clean = count >= 3;
        if (!MaidAnimationData.start(maid, clean ? "CLEANTAIL" : "tailpull", clean ? MaidAnimationData.duration("CLEANTAIL") : 14,
                MaidAnimationData.PRIORITY_INTERACTION, false)) return;
        COUNTERS.put(maid, new Counter(now + 20, clean ? 0 : count));
        QuickPull.tug(player, maid);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) COUNTERS.remove(maid);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        COUNTERS.clear();
    }
}
