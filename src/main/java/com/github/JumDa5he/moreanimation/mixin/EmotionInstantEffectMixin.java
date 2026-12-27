package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.event.EmotionStatusEvents;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 1.21 标准治疗/伤害效果已独立成类，只在其中伤害真正成功后结算。 */
@Mixin(targets = "net.minecraft.world.effect.HealOrHarmMobEffect")
public abstract class EmotionInstantEffectMixin {
    @Redirect(method = {"applyEffectTick", "applyInstantenousEffect"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean moreanimation$confirmedInstantEffect(LivingEntity target, DamageSource source, float amount) {
        boolean applied = target.hurt(source, amount);
        if (applied && target instanceof EntityMaid maid)
            EmotionStatusEvents.instantEffectApplied(maid, (MobEffect) (Object) this);
        return applied;
    }
}
