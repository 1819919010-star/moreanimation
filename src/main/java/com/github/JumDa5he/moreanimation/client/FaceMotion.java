package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.FaceInteractionState.EarPoseSnapshot;
import com.github.JumDa5he.moreanimation.client.FaceInteractionState.PoseSnapshot;
import com.github.JumDa5he.moreanimation.compat.network.FaceHitZone;
import com.github.JumDa5he.moreanimation.compat.network.FacePoseData;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

/**
 * 一名女仆自己的头部和耳部弹簧。只消费已经确认的目标，渲染时按帧插值。
 */
final class FaceMotion {
    private FacePoseData target = FacePoseData.zero();
    private boolean interactionActive;
    private final Spring headYaw = new Spring(0.24f, 0.62f, radians(6.0f));
    private final Spring headPitch = new Spring(0.24f, 0.62f, radians(6.0f));
    private final Spring headX = new Spring(0.18f, 0.60f, 0.14f);
    private final Spring headY = new Spring(0.18f, 0.60f, 0.14f);
    private final EarSprings left = new EarSprings();
    private final EarSprings right = new EarSprings();
    private static final int CLICK_REACTION_TICKS = 24;
    private static final float CHEEK_YAW_IMPULSE = radians(12), CHEEK_PITCH_IMPULSE = radians(5);
    private static final float EYE_YAW_IMPULSE = radians(24), EYE_PITCH_IMPULSE = radians(12);
    private final Spring clickYaw = new Spring(.18f, .76f, radians(24));
    private final Spring clickPitch = new Spring(.18f, .76f, radians(16));

    private int clickTicks, operationTicks;

    void click(FaceHitZone zone) {

        clickTicks = CLICK_REACTION_TICKS;
        clickYaw.kick(zone.side() * (zone.eye() ? EYE_YAW_IMPULSE : CHEEK_YAW_IMPULSE));
        clickPitch.kick(zone.eye() ? EYE_PITCH_IMPULSE : CHEEK_PITCH_IMPULSE);
    }

    void clearClick() {
        clickTicks = 0;
        clickYaw.clear();
        clickPitch.clear();
    }

    void clearAll() {
        target = FacePoseData.zero();
        headYaw.clear();
        headPitch.clear();
        headX.clear();
        headY.clear();
        left.clear();
        right.clear();
        clearClick();
    }

    void setInteraction(boolean active) {
        interactionActive = active;
        if (!active) operationTicks = 0;
    }

    void setTarget(FacePoseData target) {
        this.target = target == null || !target.finite() ? FacePoseData.zero() : target;
        if (this.target.grabMode() != FacePoseData.NONE) operationTicks = 6;
        if (this.target.grabMode() == FacePoseData.LEFT_EAR
                || this.target.grabMode() == FacePoseData.RIGHT_EAR) {
            headYaw.clear();
            headPitch.clear();
            headX.clear();
            headY.clear();
            clearClick();
        }
    }

    FacePoseData target() {
        return target;
    }

    void tick() {
        if (operationTicks > 0) operationTicks--;
        boolean face = target.grabMode() == FacePoseData.FACE;
        headYaw.tick(face ? target.headYaw() : 0);
        headPitch.tick(face ? target.headPitch() : 0);
        headX.tick(face ? target.headOffsetX() : 0);
        headY.tick(face ? target.headOffsetY() : 0);
        left.tick(target.leftYaw(), target.leftPitch(), target.leftRoll(),
                target.leftOffsetX(), target.leftOffsetY(), target.leftStretch());
        right.tick(target.rightYaw(), target.rightPitch(), target.rightRoll(),
                target.rightOffsetX(), target.rightOffsetY(), target.rightStretch());
        if (clickTicks > 0) {
            clickYaw.tick(0);
            clickPitch.tick(0);
            if (--clickTicks == 0) clearClick();
        }
    }

    PoseSnapshot snapshot() {
        return new PoseSnapshot(headYaw.renderValue() + clickYaw.renderValue(),
                headPitch.renderValue() + clickPitch.renderValue(), headX.renderValue(), headY.renderValue(),
                left.snapshot(), right.snapshot(), !interactionActive && clickTicks > 0);
    }

    private boolean isEffectivelyZero() {
        return headYaw.zero() && headPitch.zero() && headX.zero() && headY.zero()
                && left.zero() && right.zero() && clickTicks == 0 && clickYaw.zero() && clickPitch.zero();
    }

    boolean canDiscard() {
        return !interactionActive && isEffectivelyZero();
    }

    boolean interacting() {
        return interactionActive;
    }

    boolean operating() {
        return clickTicks > 0 || operationTicks > 0 || target.grabMode() != FacePoseData.NONE;
    }

    boolean holdingEar(int side) {
        return side < 0 ? target.grabMode() == FacePoseData.LEFT_EAR || !left.zero()
                : side > 0 && (target.grabMode() == FacePoseData.RIGHT_EAR || !right.zero());
    }

    private static final class EarSprings {
        private final Spring yaw = new Spring(0.24f, 0.60f, radians(6.0f));
        private final Spring pitch = new Spring(0.24f, 0.60f, radians(8.0f));
        private final Spring roll = new Spring(0.24f, 0.60f, radians(6.0f));
        private final Spring offsetX = new Spring(0.18f, 0.60f, 0.08f);
        private final Spring offsetY = new Spring(0.18f, 0.60f, 0.08f);
        private final Spring stretch = new Spring(0.18f, 0.60f, 0.04f);

        private void clear() {
            yaw.clear();
            pitch.clear();
            roll.clear();
            offsetX.clear();
            offsetY.clear();
            stretch.clear();
        }

        private void tick(float targetYaw, float targetPitch, float targetRoll,
                          float targetX, float targetY, float targetStretch) {
            yaw.tick(targetYaw);
            pitch.tick(targetPitch);
            roll.tick(targetRoll);
            offsetX.tick(targetX);
            offsetY.tick(targetY);
            stretch.tick(targetStretch);
        }

        private EarPoseSnapshot snapshot() {
            return new EarPoseSnapshot(yaw.renderValue(), pitch.renderValue(), roll.renderValue(),
                    offsetX.renderValue(), offsetY.renderValue(), Math.max(0, stretch.renderValue()));
        }

        private boolean zero() {
            return yaw.zero() && pitch.zero() && roll.zero()
                    && offsetX.zero() && offsetY.zero() && stretch.zero();
        }
    }

    private static final class Spring {
        private final float stiffness;
        private final float damping;
        private final float maxVelocity;
        private float value;
        private float previous;
        private float velocity;

        private Spring(float stiffness, float damping, float maxVelocity) {
            this.stiffness = stiffness;
            this.damping = damping;
            this.maxVelocity = maxVelocity;
        }

        private void tick(float target) {
            previous = value;
            if (!Float.isFinite(target)) target = 0;
            velocity = (velocity + (target - value) * stiffness) * damping;
            velocity = Mth.clamp(velocity, -maxVelocity, maxVelocity);
            value += velocity;
            if (!Float.isFinite(value) || !Float.isFinite(velocity)) value = velocity = 0;
            if (Math.abs(value) < 0.0003f && Math.abs(velocity) < 0.0003f && Math.abs(target) < 0.0003f) {
                value = velocity = 0;
            }
        }

        private float renderValue() {
            return Mth.lerp(Mth.clamp(Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false), 0, 1), previous, value);
        }

        private void clear() {
            value = previous = velocity = 0;
        }

        private void kick(float impulse) {
            velocity = Mth.clamp(velocity + impulse, -maxVelocity, maxVelocity);
        }

        private boolean zero() {
            return value == 0 && previous == 0 && velocity == 0;
        }
    }

    private static float radians(float degrees) {
        return (float) Math.toRadians(degrees);
    }

}
