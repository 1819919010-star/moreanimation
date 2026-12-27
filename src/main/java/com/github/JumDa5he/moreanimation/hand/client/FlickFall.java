package com.github.JumDa5he.moreanimation.hand.client;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.Animation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.AnimationPoint;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.AnimationPointQueue;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.BoneAnimation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.BoneAnimationQueue;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.molang.context.AnimationContext;
import com.github.tartaricacid.touhoulittlemaid.molang.runtime.ExpressionEvaluator;
import org.joml.Vector3f;

/** 摔倒片段的根骨从站立高度下降到 -16。坐姿只补尚未落下的距离，保留原来的起伏和回弹。 */
public final class FlickFall {
    private FlickFall() {
    }

    // 原片按普通酒狐髋高制作。迷你和小酒狐的髋高不同，不能让它们都下沉整整 16 个模型单位。
    public static float scale(float hip) {
        return hip > 0 && Float.isFinite(hip) ? Math.min(1, hip / 18.95f) : 1;
    }

    public static float relativeDrop(float keyY, float seatY, float scale) {
        float progress = Math.max(0, Math.min(1, -keyY / 16f));
        return keyY * scale - Math.max(-16, Math.min(0, seatY)) * progress;
    }

    public static boolean leg(String name) {
        return switch (name) {
            case "LeftLeg", "RightLeg", "LeftLowerLeg", "RightLowerLeg", "LeftFoot", "RightFoot" -> true;
            default -> false;
        };
    }

    // 摔倒的前半秒是站立蓄势。从坐姿开始时，等大腿抬起再让脚离开原位。
    public static float fold(double seconds) {
        float t = (float) Math.clamp((seconds - .65) / .4, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** 深屈膝时先抬膝再展开小腿，反向补偿小腿角度，使脚沿弧线越过地面。 */
    public static float kneeLift(String name, float from, float weight) {
        float arc = 4 * weight * (1 - weight);
        float lift = .94f * arc;
        return switch (name) {
            case "LeftLeg", "RightLeg" -> from > .6f ? lift : 0;
            case "LeftLowerLeg", "RightLowerLeg" -> from < -1.8f ? -lift : 0;
            default -> 0;
        };
    }

    /** 坐着起手保留原来的折腿角度，不能将已降低的髋部和站立时的直腿叠在一起。 */
    public static void legRotation(Animation sit, BoneAnimationQueue queue, String name, float weight) {
        if (sit == null || weight >= 1 || queue.rotationQueue().isEmpty()) return;
        for (var bone : sit.boneAnimations) {
            if (!bone.boneName.equals(name)) continue;
            blend(queue.rotationQueue(), bone, weight);
            return;
        }
        blend(queue.rotationQueue(), null, weight);
    }

    public static void unfold(BoneAnimationQueue queue, float weight) {
        blend(queue.rotationQueue(), null, 1 - weight);
        blend(queue.positionQueue(), null, 1 - weight);
    }

    private static void blend(AnimationPointQueue points, BoneAnimation seated, float weight) {
        var point = points.peekFirst();
        if (point == null || weight == 1) return;
        points.set(0, new AnimationPoint(0, 0, null) {
            @Override
            public Vector3f getLerpPoint(ExpressionEvaluator<AnimationContext<?>> evaluator) {
                var from = new Vector3f();
                if (seated != null && !seated.rotationKeyFrames.isEmpty())
                    from.set(seated.rotationKeyFrames.getFirst().getLerpPoint(evaluator, 0));
                float lift = seated == null ? 0 : kneeLift(seated.boneName, from.x, weight);
                from.lerp(point.getLerpPoint(evaluator), weight);
                from.x += lift;
                return from;
            }
        });
    }

    public static void gecko(Animation sit, BoneAnimationQueue queue, float hip) {
        float scale = scale(hip);
        if (queue.positionQueue().isEmpty() || sit == null && scale == 1) return;
        BoneAnimation root = null, parent = null;
        if (sit != null) {
            for (var bone : sit.boneAnimations) {
                if (bone.positionKeyFrames.isEmpty()) continue;
                if ("Root".equalsIgnoreCase(bone.boneName)) root = bone;
                else if ("MRoot".equalsIgnoreCase(bone.boneName)) parent = bone;
            }
        }
        // 小酒狐坐下时 Root 下移、MRoot 上移。保留这两个原生通道，只叠加余下的落差。
        var base = root;
        var compensation = parent;
        var original = queue.positionQueue().removeFirst();
        queue.positionQueue().addFirst(new AnimationPoint(0, 0, null) {
            @Override
            public Vector3f getLerpPoint(ExpressionEvaluator<AnimationContext<?>> evaluator) {
                var value = new Vector3f(original.getLerpPoint(evaluator));
                float seatY = initialY(base, evaluator) + initialY(compensation, evaluator);
                value.y = relativeDrop(value.y, seatY, scale);
                return value;
            }
        });
    }

    private static float initialY(BoneAnimation bone, ExpressionEvaluator<AnimationContext<?>> evaluator) {
        return bone == null ? 0 : bone.positionKeyFrames.get(0).getLerpPoint(evaluator, 0).y;
    }
}
