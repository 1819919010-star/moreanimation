package com.github.JumDa5he.moreanimation.hand.client;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.Animation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.AnimationPoint;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.BoneAnimationQueue;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.molang.context.AnimationContext;
import com.github.tartaricacid.touhoulittlemaid.molang.runtime.ExpressionEvaluator;
import org.joml.Vector3f;

/** 摔倒片段的根骨从站立高度下降到 -16。坐姿只补尚未落下的距离，保留原来的起伏和回弹。 */
public final class FlickFall {
    private FlickFall() {
    }

    public static float relativeDrop(float keyY, float seatY) {
        float progress = Math.max(0, Math.min(1, -keyY / 16f));
        return keyY - Math.max(-16, Math.min(0, seatY)) * progress;
    }

    public static void fromSeat(Animation sit, BoneAnimationQueue queue) {
        if (sit == null || queue.positionQueue().isEmpty()) return;
        for (var bone : sit.boneAnimations) {
            if (!"Root".equalsIgnoreCase(bone.boneName) || bone.positionKeyFrames.isEmpty()) continue;
            var first = bone.positionKeyFrames.get(0);
            var original = queue.positionQueue().removeFirst();
            queue.positionQueue().addFirst(new AnimationPoint(0, 0, null) {
                @Override
                public Vector3f getLerpPoint(ExpressionEvaluator<AnimationContext<?>> evaluator) {
                    var value = new Vector3f(original.getLerpPoint(evaluator));
                    float seatY = first.getLerpPoint(evaluator, 0).y;
                    // 普通模型的动作遮罩已经挡住基础根骨，所以在此显式给出绝对高度。
                    value.y = seatY + relativeDrop(value.y, seatY);
                    return value;
                }
            });
            return;
        }
    }
}
