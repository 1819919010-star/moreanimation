package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.Animation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationController;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationControllerContext;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.AnimationPointQueue;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.KeyFramePoint;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.TransitionPoint;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.bone.BoneKeyFrame;
import com.github.tartaricacid.touhoulittlemaid.molang.runtime.ExpressionEvaluator;
import org.joml.Vector3f;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.BoneAnimation;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;

import java.util.List;

import java.util.UUID;

import static com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.ILoopType.EDefaultLoopTypes.LOOP;
import static com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.ILoopType.EDefaultLoopTypes.PLAY_ONCE;

public final class GeckoTimelineCheck {
    private static final class Controller extends AnimationController<GeckoMaidEntity<?>> {
        Controller(Animation clip) {
            super(null, "parallel_6_controller", 0, null);
            currentAnimation = clip;
        }
    }

    public static void main(String[] args) {
        UUID id = UUID.randomUUID();
        Animation clip = clip();
        var lower = new BoneAnimation("MAllbody", new ReferenceArrayList<>(), new ReferenceArrayList<>(), List.of());
        clip.boneAnimations.add(lower);
        GeckoClipLibrary.addBodyAlias(clip);
        GeckoClipLibrary.addBodyAlias(clip);
        var upper = clip.boneAnimations.getLast();
        if (clip.boneAnimations.size() != 2 || !"MAllBody".equals(upper.boneName)
                || upper.positionKeyFrames != lower.positionKeyFrames || upper.rotationKeyFrames != lower.rotationKeyFrames)
            throw new AssertionError("迷你骨架转向和位移必须共用相同关键帧，重载也不能重复追加");
        Controller controller = new Controller(clip);
        var track = new GeckoTimeline(id, clip, 100, LOOP);
        if (track.matches(id, clip(), 100, LOOP) || track.matches(id, clip, 101, LOOP)
                || track.matches(id, clip, 100, PLAY_ONCE) || track.matches(UUID.randomUUID(), clip, 100, LOOP))
            throw new AssertionError("同名片段、回放轮次或持有者混用");
        track.sample(145, .25f, false);
        controller.setAnimationSpeed(0);
        equal(0, track.align(controller, 0));
        controller.setAnimationSpeed(.5);
        controller.tickOffset = 20;
        equal(5.25, track.align(controller, controller.adjustTick(21)));
        equal(5.75, controller.adjustTick(22));
        equal(6.25, track.align(controller, controller.adjustTick(23)));
        equal(0, GeckoTimeline.position(-1, 20, false));
        equal(Math.nextDown(20d), GeckoTimeline.position(100, 20, false));
        equal(0, GeckoTimeline.position(60, 20, true));
        if (Double.isFinite(GeckoTimeline.position(1, 0, false))) throw new AssertionError("无效片段不能对时");
        var local = new GeckoTimeline(id, clip, GeckoPlayback.LOCAL_TIME, LOOP);
        local.sample(500, 0, false);
        equal(6.25, local.align(controller, controller.adjustTick(23)));
        lateTransition();
        System.out.println("通过本体控制器的暂停、半速、单次对时、重播、循环、迟到首帧及同名片段隔离");
    }

    private static BoneKeyFrame at(double start) {
        return new BoneKeyFrame(start, 5, null) {
            @Override
            public Vector3f getLerpPoint(ExpressionEvaluator<?> evaluator, double progress) {
                return new Vector3f((float) progress);
            }
        };
    }

    private static void lateTransition() {
        var context = new AnimationControllerContext();
        var frames = List.of(at(0), at(5), at(10), at(15));
        for (double tick : new double[]{0, 4.75, 5, 7.5, 10, 14.5, 15, Math.nextDown(20d)}) {
            var points = new AnimationPointQueue();
            var initial = new TransitionPoint(0, 0, new Vector3f(), frames.getFirst(), context);
            points.add(initial);
            points.add(initial);
            GeckoTimeline.resume(points, frames, tick, context);
            if (!(points.getFirst() instanceof KeyFramePoint p) || p.keyframe != frames.get((int) tick / 5)
                    || points.size() != 2 || points.getLast() != initial) throw new AssertionError("首帧采样通道或区间错误");
            equal(tick - p.keyframe.getStartTick(), p.currentTick);
            GeckoTimeline.resume(points, frames, 0, context);
            if (points.getFirst() != p) throw new AssertionError("正常队列被过渡修正覆盖");
        }
    }

    private static Animation clip() {
        return new Animation("test", 20, LOOP, new ReferenceArrayList<>(), new ReferenceArrayList<>());
    }

    private static void equal(double expected, double result) {
        if (expected != result) throw new AssertionError(expected + " != " + result);
    }
}
