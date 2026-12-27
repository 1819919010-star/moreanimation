package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.Animation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.ILoopType;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationController;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationControllerContext;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.AnimationPointQueue;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.KeyFramePoint;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.TransitionPoint;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.bone.BoneKeyFrame;

import java.util.List;
import java.util.UUID;

/**
 * 控制器在首个正常帧对时，此后按自身速度播放。迟到的瞬时切换还要校正首帧队列。
 */
final class GeckoTimeline {
    private final UUID maid;
    private final Animation clip;
    private final long start;
    private final ILoopType loop;
    private boolean aligned;
    private double elapsed;

    GeckoTimeline(UUID maid, Animation clip, long start, ILoopType loop) {
        this.maid = maid;
        this.clip = clip;
        this.start = start;
        this.loop = loop;
    }

    boolean owns(UUID id, Animation animation) {
        return clip == animation && maid.equals(id);
    }

    boolean matches(UUID id, Animation animation, long tick, ILoopType mode) {
        return owns(id, animation) && start == tick && loop == mode;
    }

    void sample(long now, float partial, boolean transitioning) {
        if (transitioning) aligned = false;
        if (!aligned) elapsed = Math.max(0, (double) now - start + partial);
    }

    double align(AnimationController<?> controller, double localTick) {
        if (start == GeckoPlayback.LOCAL_TIME || controller.getCurrentAnimation() != clip) return localTick;
        if (aligned) {
            // 本体到达片长就停发骨骼队列。要求停帧时持续采样末姿，直到该动作退出。
            return loop == ILoopType.EDefaultLoopTypes.HOLD_ON_LAST_FRAME && localTick >= clip.animationLength
                    ? Math.nextDown(clip.animationLength) : localTick;
        }
        double speed = controller.getAnimationSpeed();
        double position = position(elapsed, clip.animationLength, loop.isRepeatingAfterEnd());
        if (!Double.isFinite(position) || !Double.isFinite(speed) || speed <= 0) return localTick;

        // 原生下一帧使用 (原始时间 - tickOffset) * speed，不改动动画谓词和指令的执行次数。
        double offset = controller.tickOffset + (localTick - position) / speed;
        if (!Double.isFinite(offset)) return localTick;
        controller.tickOffset = offset;
        aligned = true;
        return position;
    }

    /**
     * 本体即使把过渡设为零，也会先把第零帧写到队列，下一帧才走正常对时。
     * 重新追踪转身中的女仆时，侧尾已经在服务器进度上，身体也应当从同一时刻开始。
     * 只替换当前过渡点，不推进控制器，不再次触发粒子、指令或声音。
     */
    static void resumeInstant(AnimationController<?> controller, double elapsed, boolean looping) {
        if (elapsed < 1 || controller.transitionLengthTicks != 0) return;
        double tick = position(elapsed, controller.getCurrentAnimation().animationLength, looping);
        if (!Double.isFinite(tick)) return;
        var context = new AnimationControllerContext();
        context.setAnimTime(tick / 20);
        for (var queue : controller.getBoneAnimationQueues()) {
            var clip = queue.animation;
            if (clip == null) continue;
            resume(queue.rotationQueue(), clip.rotationKeyFrames, tick, context);
            resume(queue.positionQueue(), clip.positionKeyFrames, tick, context);
            resume(queue.scaleQueue(), clip.scaleKeyFrames, tick, context);
        }
    }

    static void resume(AnimationPointQueue points, List<BoneKeyFrame> frames,
                       double tick, AnimationControllerContext context) {
        if (!(points.peekFirst() instanceof TransitionPoint) || frames.isEmpty()) return;
        int low = 0, high = frames.size();
        while (low + 1 < high) {
            int mid = (low + high) >>> 1;
            if (frames.get(mid).getStartTick() <= tick) low = mid;
            else high = mid;
        }
        var key = frames.get(low);
        points.set(0, new KeyFramePoint(Math.max(0, tick - key.getStartTick()), key, context));
    }

    static double position(double elapsed, double length, boolean looping) {
        if (!(length > 0) || !Double.isFinite(elapsed)) return Double.NaN;
        double tick = Math.max(0, elapsed);
        // 单次片段在边界上会立即停播。迟到时先保留最后一个可采样姿态。
        return looping ? tick % length : Math.min(tick, Math.nextDown(length));
    }
}
