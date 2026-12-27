package com.github.JumDa5he.moreanimation.moodvfx;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** 主人真正完成进食后才查询观察者，和女仆自己的进食结算分开。 */
@EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class OwnerFoodMoodEvent {
    private static final Set<LivingEntityUseItemEvent.Finish> SEEN =
            Collections.newSetFromMap(new WeakHashMap<>());

    private OwnerFoodMoodEvent() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void finishedEating(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer owner) || !owner.isAlive()
                || owner.isRemoved() || owner.isSpectator()) return;
        // 1.21 的完成入口先复制原栈再消费；最后一口变成空栈、碗或瓶也能识别原食物。
        ItemStack food = event.getItem();
        if (food.isEmpty() || food.getFoodProperties(owner) == null
                || !completedConsumption(owner, food, event.getResultStack()) || !SEEN.add(event)) return;
        double range = MoodVisualController.OWNER_FOOD_OBSERVE_RANGE;
        var maids = owner.serverLevel().getEntitiesOfClass(EntityMaid.class,
                owner.getBoundingBox().inflate(range), maid -> MoodVisualController.canObserveFoodOwner(maid, owner));
        for (EntityMaid maid : maids) MoodVisualController.ownerFinishedEating(maid, food);
    }

    private static boolean completedConsumption(ServerPlayer owner, ItemStack before, ItemStack after) {
        // 创造模式保留原食物数量；普通模式必须已经消耗，拒绝完成方法返回原栈但没有消费的物品。
        return owner.getAbilities().instabuild || after.isEmpty()
                || !ItemStack.isSameItemSameComponents(before, after) || after.getCount() < before.getCount();
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) { SEEN.clear(); }
}
