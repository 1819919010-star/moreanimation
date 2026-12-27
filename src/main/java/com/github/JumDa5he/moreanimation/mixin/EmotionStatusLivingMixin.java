package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.event.EmotionStatusEvents;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.Holder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.common.EffectCure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 从效果表成功变更和伤害中实际起床位置取证，不修改本体结果。 */
@Mixin(LivingEntity.class)
public abstract class EmotionStatusLivingMixin {
    @Unique private boolean moreanimation$attackWasSleeping;

    @Inject(method = "onEffectAdded", at = @At("TAIL"))
    private void moreanimation$effectAdded(MobEffectInstance effect, Entity source, CallbackInfo ci) {
        if ((Object) this instanceof EntityMaid maid) EmotionStatusEvents.effectAdded(maid, effect);
    }

    @Inject(method = "removeEffectNoUpdate", at = @At("RETURN"))
    private void moreanimation$effectRemoved(Holder<MobEffect> effect, CallbackInfoReturnable<MobEffectInstance> cir) {
        if (cir.getReturnValue() != null && (Object) this instanceof EntityMaid maid)
            EmotionStatusEvents.reconcileEffects(maid);
    }

    @Inject(method = "removeAllEffects", at = @At("RETURN"))
    private void moreanimation$effectsCleared(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof EntityMaid maid) EmotionStatusEvents.reconcileEffects(maid);
    }

    @Inject(method = "removeEffectsCuredBy", at = @At("RETURN"), remap = false)
    private void moreanimation$effectsCured(EffectCure cure, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof EntityMaid maid) EmotionStatusEvents.reconcileEffects(maid);
    }

    @Inject(method = "tickEffects", at = @At("RETURN"))
    private void moreanimation$effectsExpired(CallbackInfo ci) {
        if ((Object) this instanceof EntityMaid maid) EmotionStatusEvents.reconcileEffects(maid);
    }

    @Inject(method = "hurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;stopSleeping()V"))
    private void moreanimation$beforeAttackWake(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        moreanimation$attackWasSleeping = (Object) this instanceof EntityMaid maid && !maid.level().isClientSide()
                && maid.isSleeping() && (source.getEntity() != null || source.getDirectEntity() instanceof Projectile);
    }

    @Inject(method = "hurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;stopSleeping()V", shift = At.Shift.AFTER))
    private void moreanimation$afterAttackWake(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (moreanimation$attackWasSleeping && (Object) this instanceof EntityMaid maid && !maid.isSleeping())
            EmotionStatusEvents.attackedAwake(maid);
        moreanimation$attackWasSleeping = false;
    }
}
