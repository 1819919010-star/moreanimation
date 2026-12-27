package com.github.JumDa5he.moreanimation.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Mob.class)
public interface MobAttackTargetAccessor {
    // 女仆的 getTarget 通常只读脑记忆，附属也可能通过原版 setTarget 写入这个字段。
    @Accessor("target")
    LivingEntity moreanimation$getMobAttackTarget();
}
