package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.event.ThunderSleepEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

/** 当前承重姿态的参数。角度以度为单位，频率以赫兹为单位，正无穷阈值表示没有站立支撑。 */
public enum ImpactResponseProfile {
    STANDING(1.10, 1.10, 30, 30, 1.00, 1.00, 1.00, 1.25, .85, .24, 1.00, 1.00f),
    WALKING(1.05, 1.10, 30, 30, 1.00, .95, .92, 1.30, .85, .30, 1.00, 1.00f),
    SITTING(1.25, 1.25, 29, 26, 1.16, 1.20, .52, 1.18, .89, Double.POSITIVE_INFINITY, 1.00, .90f),
    SACK_STANDING(1.30, 1.30, 30, 30, 1.00, 1.00, 1.00, 1.20, .83, Double.POSITIVE_INFINITY, 1.00, 1.00f),
    SACK_SITTING(1.48, 1.48, 29, 26, 1.16, 1.20, .52, 1.13, .87, Double.POSITIVE_INFINITY, 1.00, .90f),
    SLEEPING(1.30, 1.30, 14, 12, .75, .54, .50, 1.07, .91, Double.POSITIVE_INFINITY, .94, .64f),
    SPECIAL_SLEEPING(1.15, 1.15, 11, 9, .60, .40, .38, 1.12, .94, Double.POSITIVE_INFINITY, .94, .48f),
    INTERACTION(1.00, 1.00, 23, 21, .90, .86, .70, 1.22, .88, .29, 1.00, .82f);

    final double rollGain, pitchGain, maxRollAngle, maxPitchAngle, headLagGain, armReactionGain;
    final double torsoOffsetGain, springFrequency, dampingRatio, stepThreshold, recoveryTimeScale;
    private final float tailGain;

    ImpactResponseProfile(double rollGain, double pitchGain, double maxRollAngle, double maxPitchAngle,
                          double headLagGain, double armReactionGain, double torsoOffsetGain,
                          double springFrequency, double dampingRatio, double stepThreshold,
                          double recoveryTimeScale, float tailGain) {
        this.rollGain = rollGain;
        this.pitchGain = pitchGain;
        this.maxRollAngle = maxRollAngle;
        this.maxPitchAngle = maxPitchAngle;
        this.headLagGain = headLagGain;
        this.armReactionGain = armReactionGain;
        this.torsoOffsetGain = torsoOffsetGain;
        this.springFrequency = springFrequency;
        this.dampingRatio = dampingRatio;
        this.stepThreshold = stepThreshold;
        this.recoveryTimeScale = recoveryTimeScale;
        this.tailGain = tailGain;
    }

    public float tailGain() { return tailGain; }

    public static ImpactResponseProfile select(EntityMaid maid) {
        if (maid.isSleeping()) return ThunderSleepEvent.isActive(maid) ? SPECIAL_SLEEPING : SLEEPING;
        boolean seated = maid.isPassenger() || maid.isOrderedToSit() || maid.isInSittingPose() || maid.isMaidInSittingPose();
        if (com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid).active()) return seated ? SACK_SITTING : SACK_STANDING;
        if (seated) return SITTING;
        if (InteractionAnimationGuard.type(maid) != null) return INTERACTION;
        return maid.walkAnimation.speed() > .10f ? WALKING : STANDING;
    }

    double omega() {
        return 2 * Math.PI * springFrequency * recoveryTimeScale * CollisionReactionConfig.FREQUENCY.get() / 1.25;
    }

    double damping() {
        return Math.max(.05, Math.min(1, dampingRatio + CollisionReactionConfig.DAMPING.get() - .85));
    }
}
