package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.moodvfx.MaidMoodGameplayEvents;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 1.21 的进食通过 consume 扣除食物，在原调用成功后按真实减少量结算。 */
@Mixin(LivingEntity.class)
public abstract class MaidFoodConsumptionMixin {
    @Redirect(method = "eat(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)Lnet/minecraft/world/item/ItemStack;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V"))
    private void moreanimation$confirmedFoodUnit(ItemStack food, int amount, LivingEntity consumer) {
        int before = food.getCount();
        boolean edible = (Object) this instanceof EntityMaid && !consumer.level().isClientSide()
                && food.getFoodProperties(consumer) != null;
        ItemStack beforeFood = edible ? food.copy() : ItemStack.EMPTY;
        food.consume(amount, consumer);
        if (edible && (Object) this instanceof EntityMaid maid && !maid.level().isClientSide()) {
            MaidMoodGameplayEvents.foodConsumed(maid, beforeFood, Math.max(0, before - food.getCount()));
        }
    }
}
