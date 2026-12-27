package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.moodvfx.MaidMoodGameplayEvents;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 本体 EntityMaid.eat 的父类只在确认可食用后到达此处，紧随实际扣除单位结算。 */
@Mixin(LivingEntity.class)
public abstract class MaidFoodConsumptionMixin {
    @Redirect(method = "eat", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"))
    private void moreanimation$confirmedFoodUnit(ItemStack food, int amount) {
        if ((Object) this instanceof EntityMaid maid && !maid.level().isClientSide()) {
            ItemStack beforeFood = food.copy();
            int before = food.getCount();
            food.shrink(amount);
            MaidMoodGameplayEvents.foodConsumed(maid, beforeFood, Math.max(0, before - food.getCount()));
        } else {
            food.shrink(amount);
        }
    }
}
