package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.compat.animation.DeathPresentation;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingEntityDeathMixin implements DeathPresentation {
    @Unique
    private int moreanimation$remaining;

    @Override
    public void moreanimation$delayRemoval(int ticks) {
        moreanimation$remaining = Math.max(0, ticks);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void moreanimation$clearAfterRevival(CallbackInfo ci) {
        if (moreanimation$remaining > 0 && (Object) this instanceof EntityMaid maid && maid.isAlive()) {
            moreanimation$remaining = 0;
        }
    }

    @Shadow
    public int deathTime;

    @Inject(method = "tickDeath", at = @At("HEAD"), cancellable = true)
    private void moreanimation$playAnimationBeforeRemoval(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (moreanimation$remaining <= 0 || !(self instanceof EntityMaid)) return;
        if (moreanimation$remaining > 1) {
            --moreanimation$remaining;
            deathTime = 0;
            self.hurtTime = 2;
            self.hurtDuration = 2;
            ci.cancel();
            return;
        }
        deathTime = 0;
        self.hurtTime = 2;
        self.hurtDuration = 2;
        if (!self.level().isClientSide()) {
            self.level().broadcastEntityEvent(self, (byte) 60);
            self.remove(Entity.RemovalReason.KILLED);
        }
        ci.cancel();
    }
}
