package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.Animation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.ILoopType;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationController;

import java.util.UUID;

/**
 * 一次播放只在首个非过渡帧对时，后续仍按控制器自身的速度播放。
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

    static double position(double elapsed, double length, boolean looping) {
        if (!(length > 0) || !Double.isFinite(elapsed)) return Double.NaN;
        double tick = Math.max(0, elapsed);
        // 单次片段在边界上会立即停播。迟到时先保留最后一个可采样姿态。
        return looping ? tick % length : Math.min(tick, Math.nextDown(length));
    }
}
