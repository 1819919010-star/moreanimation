package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.animation.CutePatchGrab;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 普通抓取和直接抓取都经过同一入口。拒绝时沿用补丁的独占事件提示。 */
@Pseudo
@Mixin(targets = "cn.autoforged.maidpatch.GrabHandler", remap = false)
public abstract class CutePatchGrabMixin {
    @Shadow
    public static boolean isActive(EntityMaid maid) {
        throw new AssertionError();
    }

    @Shadow
    public static EntityMaid getGrabbedMaid(Player player) {
        throw new AssertionError();
    }

    @Inject(method = "register()V", at = @At("RETURN"))
    private static void moreanimation$bind(CallbackInfo ci) {
        CutePatchGrab.bind(CutePatchGrabMixin::isActive, CutePatchGrabMixin::getGrabbedMaid);
    }

    @Inject(method = "startInternal(Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;Lnet/minecraft/server/level/ServerPlayer;ZZ)Ljava/lang/String;",
            at = @At("HEAD"), cancellable = true)
    private static void moreanimation$check(EntityMaid maid, ServerPlayer player, boolean ear, boolean direct,
                                             CallbackInfoReturnable<String> cir) {
        if (InteractionAnimationGuard.protectedMaid(maid) || InteractionAnimationGuard.playerBusy(player.getUUID())
                || SustainedForceSessions.controlled(maid) || SustainedForceSessions.deferPosture(maid)
                || SustainedForceSessions.playerBusy(player)
                || MaidAnimationData.activePriority(maid) >= MaidAnimationData.PRIORITY_INJURED) {
            cir.setReturnValue("女仆正在进行其它独占事件");
        }
    }

    @Inject(method = "startInternal(Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;Lnet/minecraft/server/level/ServerPlayer;ZZ)Ljava/lang/String;",
            at = @At("RETURN"))
    private static void moreanimation$started(EntityMaid maid, ServerPlayer player, boolean ear, boolean direct,
                                               CallbackInfoReturnable<String> cir) {
        // 补丁返回空值表示成功。失败时应保留原动作及其播放进度。
        if (cir.getReturnValue() == null && MaidAnimationData.isActive(maid)) MaidAnimationData.stop(maid);
    }
}
