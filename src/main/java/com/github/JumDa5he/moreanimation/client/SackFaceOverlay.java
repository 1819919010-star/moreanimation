package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.AnimationPoint;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.AnimationPointQueue;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.BoneAnimationQueue;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.molang.context.AnimationContext;
import com.github.tartaricacid.touhoulittlemaid.molang.runtime.ExpressionEvaluator;
import org.joml.Vector3f;

import java.util.Set;

/** 从原 afraid 中只取真实面部轨道，保留眼部高光、颈部和其他身体骨骼的原有控制权。 */
public final class SackFaceOverlay {
    public static final Set<String> BONES = Set.of("EyeBrow", "Eyelid", "RightEyelid", "kongju",
            "weixiao", "Mouth_chill", "Mouth_smile", "jingya", "xiao");

    private SackFaceOverlay() {}

    /** 眩晕时允许原有轻微摇头，直接抓着头或耳朵时只动五官。 */
    public static boolean heldFaceBone(com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid maid, String bone) {
        if ("Head".equals(bone) && "dizziness".equals(
                com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData.effectiveExpression(maid))) {
            var frame = com.github.JumDa5he.moreanimation.collision.client.SustainedForcePose.frame(maid);
            return frame == null || frame.ended() || !(frame.region().ear()
                    || frame.region() == com.github.JumDa5he.moreanimation.collision.HitRegion.HEAD);
        }
        return switch (bone) {
            case "Head", "Ear", "Left_ear", "Right_ear" -> false;
            default -> true;
        };
    }

    /** 只在解除后的短暂过渡中混合；本帧有底层输出时，以真实底层结果为起点。 */
    public static void blendGecko(BoneAnimationQueue queue, float weight) {
        var snapshot = queue.topLevelSnapshot;
        var initial = snapshot.bone.getInitialSnapshot();
        var pos = snapshot.isCurrentlyRunningPositionAnimation ? snapshot : initial;
        var scale = snapshot.isCurrentlyRunningScaleAnimation ? snapshot : initial;
        blend(queue.positionQueue(), pos.positionOffsetX, pos.positionOffsetY, pos.positionOffsetZ, weight);
        blend(queue.scaleQueue(), scale.scaleValueX, scale.scaleValueY, scale.scaleValueZ, weight);
    }

    private static void blend(AnimationPointQueue queue, float x, float y, float z, float weight) {
        var target = queue.peekFirst();
        if (target == null) return;
        queue.set(0, new AnimationPoint(0, 0, null) {
            @Override public Vector3f getLerpPoint(ExpressionEvaluator<AnimationContext<?>> evaluator) {
                return new Vector3f(x, y, z).lerp(target.getLerpPoint(evaluator), weight);
            }
        });
    }
}
