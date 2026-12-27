package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidBedTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 入睡任务会直接把女仆放回床头。只暂缓这个任务，其他日程、寻路和注视仍照常更新。 */
@Mixin(value = MaidBedTask.class, remap = false)
public abstract class MaidBedLiftMixin {
    @Inject(method = "checkExtraStartConditions(Lnet/minecraft/server/level/ServerLevel;Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;)Z",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void moreanimation$deferSleep(ServerLevel level, EntityMaid maid, CallbackInfoReturnable<Boolean> result) {
        if (SustainedForceSessions.deferSleep(maid)) result.setReturnValue(false);
    }
}
