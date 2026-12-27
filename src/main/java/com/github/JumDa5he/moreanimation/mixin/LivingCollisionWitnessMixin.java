package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.collision.CollisionContacts;
import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingCollisionWitnessMixin {
    @Inject(method = "doPush", at = @At("HEAD"), cancellable = true)
    private void moreanimation$observeMaidContact(Entity other, CallbackInfo ci) {
        LivingEntity self = (LivingEntity)(Object)this;
        if (!self.level().isClientSide && SustainedForceSessions.controlsPair(self,other)) {
            ci.cancel();
            return;
        }
        if (self instanceof EntityMaid maid && other instanceof ServerPlayer player) CollisionContacts.witness(maid, player);
        else if (self instanceof ServerPlayer player && other instanceof EntityMaid maid) CollisionContacts.witness(maid, player);
        else if (self instanceof EntityMaid maid &&
                com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid).active()) CollisionContacts.witness(maid, other);
        if (other instanceof EntityMaid maid && !(self instanceof ServerPlayer)
                && com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid).active()) CollisionContacts.witness(maid, self);
    }
}
