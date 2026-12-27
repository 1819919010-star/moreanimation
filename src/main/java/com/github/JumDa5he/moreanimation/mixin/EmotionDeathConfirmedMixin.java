package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.event.ConfirmedMaidDeathEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidAmbientReactionEvent;
import com.github.JumDa5he.moreanimation.sack.SackInteractions;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.MinecraftForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 死亡事件可被其他监听器取消；实际 dead 状态新成立后才结算观察者反应。
 */
@Mixin(LivingEntity.class)
public abstract class EmotionDeathConfirmedMixin {
    @Shadow
    protected boolean dead;
    @Unique
    private boolean moreanimation$wasDead;

    @Inject(method = "die", at = @At("HEAD"))
    private void moreanimation$beforeDeath(DamageSource source, CallbackInfo ci) {
        moreanimation$wasDead = dead;
    }

    @Inject(method = "die", at = @At("RETURN"))
    private void moreanimation$confirmedDeath(DamageSource source, CallbackInfo ci) {
        LivingEntity entity = (LivingEntity) (Object) this;
        if (moreanimation$wasDead || !dead || entity.level().isClientSide()) return;
        if (entity instanceof EntityMaid maid) {
            MinecraftForge.EVENT_BUS.post(new ConfirmedMaidDeathEvent(maid, source));
            SackInteractions.confirmedDeath(maid);
        }
        MaidAmbientReactionEvent.confirmedDeath(entity, source);
    }
}
