package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/**
 * 追踪快照有时先于实体包。按到达顺序短暂等待，严格限定容量、维度、实体身份和世界寿命。
 */
@Mod.EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class ClientMaidInbox {
    private record Pending(MaidRef ref, long expires, Consumer<EntityMaid> apply) {
    }

    private static final int LIMIT = 1024;
    private static final int WAIT_TICKS = 60;
    private static final ArrayDeque<Pending> PENDING = new ArrayDeque<>();
    private static long clock;

    private ClientMaidInbox() {
    }

    public static void accept(MaidRef target, Consumer<EntityMaid> apply) {
        var level = Minecraft.getInstance().level;
        if (!target.in(level)) return;
        var maid = target.resolve(level);
        if (maid != null) {
            // 新包到达时实体可能刚刚生成，必须先交付同一对象之前的更新。
            if (!PENDING.isEmpty()) flush(target, maid);
            apply.accept(maid);
        } else if (level.getEntity(target.id()) == null) {
            if (PENDING.size() == LIMIT) PENDING.removeFirst();
            PENDING.addLast(new Pending(target, clock + WAIT_TICKS, apply));
        }
    }

    private static void flush(MaidRef target, EntityMaid maid) {
        for (int i = PENDING.size(); i > 0; i--) {
            Pending next = PENDING.removeFirst();
            if (next.expires() < clock) continue;
            if (next.ref().equals(target)) next.apply().accept(maid);
            else PENDING.addLast(next);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        clock++;
        var level = Minecraft.getInstance().level;
        for (int i = PENDING.size(); i > 0; i--) {
            Pending next = PENDING.removeFirst();
            if (next.expires() < clock || !next.ref().in(level)) continue;
            var maid = next.ref().resolve(level);
            if (maid != null) next.apply().accept(maid);
            else if (level.getEntity(next.ref().id()) == null) PENDING.addLast(next);
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid && !PENDING.isEmpty()) {
            var target = new MaidRef(maid);
            PENDING.removeIf(p -> p.ref().equals(target));
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) PENDING.clear();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        PENDING.clear();
    }
}
