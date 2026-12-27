package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.moodvfx.MaidMoodGameplayEvents;
import com.github.tartaricacid.touhoulittlemaid.api.block.IMaidEdibleBlock;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidStealEdibleUseTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 只包裹偷吃分支的真实消费，不把摆放食物或寻找食物当作进食。 */
@Mixin(value = MaidStealEdibleUseTask.class, remap = false)
public abstract class MaidStealFoodConsumptionMixin {
    @Redirect(method = "handle(Lnet/minecraft/server/level/ServerLevel;Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;Lnet/minecraft/world/entity/ai/behavior/PositionTracker;Lcom/github/tartaricacid/touhoulittlemaid/entity/ai/edible/MaidEdibleBlockAction;)V",
            at = @At(value = "INVOKE", target = "Lcom/github/tartaricacid/touhoulittlemaid/api/block/IMaidEdibleBlock;consume(Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z", remap = false), remap = false)
    private boolean moreanimation$confirmedStolenFood(IMaidEdibleBlock edible, EntityMaid maid, BlockPos pos, BlockState state) {
        return MaidMoodGameplayEvents.consumeBlock(edible, maid, pos, state);
    }
}
