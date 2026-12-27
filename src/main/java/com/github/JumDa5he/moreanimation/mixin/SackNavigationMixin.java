package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PathNavigation.class)
public abstract class SackNavigationMixin {
    @Shadow @Final protected Mob mob;

    @Inject(method="createPath(Ljava/util/Set;IZIF)Lnet/minecraft/world/level/pathfinder/Path;", at=@At("HEAD"), cancellable=true)
    private void moreanimation$sackPath(Set<BlockPos> targets, int pad, boolean offset, int accuracy, float distance, CallbackInfoReturnable<Path> result) {
        if (mob instanceof EntityMaid maid && (MaidSackState.of(maid).active()
                || com.github.JumDa5he.moreanimation.collision.SustainedForceSessions.navigationPaused(maid))) result.setReturnValue(null);
    }

    @Inject(method="moveTo(Lnet/minecraft/world/level/pathfinder/Path;D)Z", at=@At("HEAD"), cancellable=true)
    private void moreanimation$sackMove(Path path, double speed, CallbackInfoReturnable<Boolean> result) {
        if (mob instanceof EntityMaid maid && (MaidSackState.of(maid).active()
                || com.github.JumDa5he.moreanimation.collision.SustainedForceSessions.navigationPaused(maid))) result.setReturnValue(false);
    }
}
