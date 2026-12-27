package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackConfig;
import com.github.JumDa5he.moreanimation.sack.SackFootprint;
import com.github.JumDa5he.moreanimation.sack.SackPhysics;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class SackFrustumMixin {
    // 矮碰撞盒离开屏幕时，伸向一侧的袋口和头发可能仍在画面内。
    @Inject(method="shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z",
            at=@At("RETURN"),cancellable=true)
    private void moreanimation$sackInView(Entity mob, Frustum frustum, double x, double y, double z,
                                          CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() || !(mob instanceof EntityMaid maid) || !maid.shouldRender(x,y,z)) return;
        var sack = MaidSackState.of(maid);
        if (!sack.active() || !(sack.open() ? SackConfig.OPEN_RENDER : SackConfig.CLOSED_RENDER).get()) return;
        var phase = SackPhysics.of(maid).phase();
        if (phase == SackPhysics.Phase.STABLE || phase == SackPhysics.Phase.STAGGERING) return;
        double time = maid.level().getGameTime() + (double) Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        double pad = .5 + Math.max(0, SackConfig.SCALE.get() - 1) * SackPhysics.restWidth(maid);
        if (frustum.isVisible(SackFootprint.bounds(maid,time).inflate(pad))) result.setReturnValue(true);
    }
}
