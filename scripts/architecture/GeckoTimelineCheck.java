package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.Animation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationController;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;

import java.util.UUID;

import static com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.ILoopType.EDefaultLoopTypes.HOLD_ON_LAST_FRAME;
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
        var hold = new GeckoTimeline(id, clip, 100, HOLD_ON_LAST_FRAME);
        hold.sample(100, 0, false);
        equal(0, hold.align(controller, 0));
        equal(19.75, hold.align(controller, 19.75));
        equal(Math.nextDown(20d), hold.align(controller, 20));
        equal(Math.nextDown(20d), hold.align(controller, 300));
        equal(300, hold.align(new Controller(clip()), 300));
        var once = new GeckoTimeline(id, clip, 100, PLAY_ONCE);
        once.sample(100, 0, false);
        equal(0, once.align(controller, 0));
        equal(300, once.align(controller, 300));
        equal(300, track.align(controller, 300));
        System.out.println("通过本体控制器的暂停、半速、单次对时、末帧保持、重播、循环及同名片段隔离");
    }

    private static Animation clip() {
        return new Animation("test", 20, LOOP, new ReferenceArrayList<>(), new ReferenceArrayList<>());
    }

    private static void equal(double expected, double result) {
        if (expected != result) throw new AssertionError(expected + " != " + result);
    }
}
