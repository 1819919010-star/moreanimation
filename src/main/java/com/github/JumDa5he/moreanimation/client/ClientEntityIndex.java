package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 只存客户端编号。重新取实体时核对 UUID，换维度或重新追踪不会持有旧世界。
 */
@Mod.EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class ClientEntityIndex {
    private static final Map<UUID, Integer> IDS = new HashMap<>();

    private ClientEntityIndex() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void join(EntityJoinLevelEvent event) {
        var entity = event.getEntity();
        if (event.getLevel().isClientSide() && (entity instanceof EntityMaid || entity instanceof Player)) {
            IDS.put(entity.getUUID(), entity.getId());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) IDS.remove(event.getEntity().getUUID(), event.getEntity().getId());
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) IDS.clear();
    }

    public static LivingEntity living(UUID id) {
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        Integer number = IDS.get(id);
        if (number != null && level.getEntity(number) instanceof LivingEntity entity
                && !entity.isRemoved() && id.equals(entity.getUUID())) return entity;
        return level.getPlayerByUUID(id);
    }

    public static EntityMaid maid(UUID id) {
        return living(id) instanceof EntityMaid maid ? maid : null;
    }
}
