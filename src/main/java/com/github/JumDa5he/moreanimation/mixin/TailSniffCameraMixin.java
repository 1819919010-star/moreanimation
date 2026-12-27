package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.client.FaceFraming;
import com.github.JumDa5he.moreanimation.client.TailSniffCamera;
import com.github.JumDa5he.moreanimation.groom.GroomingClient;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class TailSniffCameraMixin {
    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    public abstract Vec3 getPosition();

    @Shadow
    public abstract float getYRot();

    @Shadow
    public abstract float getXRot();

    @Inject(method = "setup", at = @At("RETURN"))
    private void moreanimation$interactionView(BlockGetter level, Entity entity, boolean detached,
                                               boolean mirrored, float partialTick, CallbackInfo ci) {
        var grooming = GroomingClient.view(getPosition());
        if (grooming != null) {
            this.detached = false;
            setPosition(grooming.position());
            setRotation(grooming.yaw(), grooming.pitch());
            return;
        }
        var view = TailSniffCamera.view();
        if (view != null) {
            setPosition(view.position());
            setRotation(view.yaw(), view.pitch());
            return;
        }
        float pitch = FaceFraming.pitch(entity, getXRot());
        if (pitch != getXRot()) setRotation(getYRot(), pitch);
    }
}
