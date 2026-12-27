package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.event.EmotionStatusEvents;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;

/** 喝下、指令赋予和喷溅/滞留瞬时效果均在真正成功作用后结算。 */
@Mixin(MobEffect.class)
public abstract class EmotionInstantEffectMixin {
    // 从瞬时伤害分支开始观察，前面的中毒与凋零伤害各自保留原有处理。
    @Redirect(method = {"applyEffectTick", "applyInstantenousEffect"},
            slice = @Slice(from = @At(value = "FIELD", ordinal = 0,
                    target = "Lnet/minecraft/world/effect/MobEffects;HARM:Lnet/minecraft/world/effect/MobEffect;")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean moreanimation$confirmedInstantEffect(LivingEntity target, DamageSource source, float amount) {
        boolean applied = target.hurt(source, amount);
        if (applied && target instanceof EntityMaid maid)
            EmotionStatusEvents.instantEffectApplied(maid, (MobEffect) (Object) this);
        return applied;
    }
}
