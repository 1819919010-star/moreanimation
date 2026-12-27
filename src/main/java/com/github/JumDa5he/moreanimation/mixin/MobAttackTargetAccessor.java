package com.github.JumDa5he.moreanimation.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Mob.class)
public interface MobAttackTargetAccessor {
    /** 读取附属通过原版 setTarget 设置、但女仆的 getTarget 不会返回的目标。 */
    @Accessor("target")
    LivingEntity moreanimation$getMobAttackTarget();
}
