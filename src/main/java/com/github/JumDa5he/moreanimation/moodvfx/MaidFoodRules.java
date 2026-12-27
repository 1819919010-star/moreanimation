package com.github.JumDa5he.moreanimation.moodvfx;

import com.github.tartaricacid.touhoulittlemaid.api.task.meal.IMaidMeal;
import com.github.tartaricacid.touhoulittlemaid.config.subconfig.MaidConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.event.MaidMealRegConfigEvent;
import net.minecraft.world.item.ItemStack;

/**
 * 沿用本体三类膳食的黑名单、正则展开和数据包标签，不自建物品名单。
 */
public final class MaidFoodRules {
    private MaidFoodRules() {
    }

    public static boolean isBlacklistedFood(EntityMaid maid, ItemStack stack) {
        return maid != null && !stack.isEmpty() && stack.getFoodProperties(maid) != null && listed(stack);
    }

    public static boolean isBlacklistedFood(ItemStack stack) {
        return !stack.isEmpty() && stack.getFoodProperties(null) != null && listed(stack);
    }

    /**
     * 仅供已经成功消费的食物使用，方块蛋糕等没有普通食物组件也可按明确黑名单判定。
     */
    public static boolean isBlacklistedConsumedFood(EntityMaid maid, ItemStack stack) {
        return maid != null && !stack.isEmpty() && listed(stack);
    }

    private static boolean listed(ItemStack stack) {
        // 本体默认三类 canMaidEat 均转调静态膳食规则，没有按女仆保存的另一份黑名单。
        return IMaidMeal.isBlockList(stack, MaidConfig.MAID_WORK_MEALS_BLOCK_LIST.get())
                || IMaidMeal.isBlockList(stack, MaidMealRegConfigEvent.WORK_MEAL_REGEX)
                || IMaidMeal.isBlockList(stack, MaidConfig.MAID_HOME_MEALS_BLOCK_LIST.get())
                || IMaidMeal.isBlockList(stack, MaidMealRegConfigEvent.HOME_MEAL_REGEX)
                || IMaidMeal.isBlockList(stack, MaidConfig.MAID_HEAL_MEALS_BLOCK_LIST.get())
                || IMaidMeal.isBlockList(stack, MaidMealRegConfigEvent.HEAL_MEAL_REGEX);
    }
}
