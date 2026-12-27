package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.BodyPlayback;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.AnimationState;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.Animation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.AnimationBuilder;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.ILoopType;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.controller.AnimationController;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.event.predicate.AnimationEvent;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.resource.GeckoLibCache;
import net.minecraft.core.particles.ParticleTypes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 控制器的过渡和播放速度按控制器实例保存，缺片段或退出专用动作时交还原值。
 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class GeckoPlayback {
    public static final long LOCAL_TIME = Long.MIN_VALUE;
    private static final Map<AnimationController<?>, GeckoTimeline> PLAYING = new WeakHashMap<>();
    private static final Map<AnimationController<?>, Double> TRANSITIONS = new WeakHashMap<>();
    private static final Map<AnimationController<?>, Double> SPEEDS = new WeakHashMap<>();

    private GeckoPlayback() {
    }

    @SubscribeEvent
    public static void particles(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof EntityMaid maid) || !maid.level().isClientSide) return;
        // 静止时原版要等一段时间才把身体转向头部。相拥已在服务端对齐，两个渲染后端都应立即跟上。
        if (InteractionAnimationGuard.type(maid) == InteractionAnimationGuard.Kind.MAID_PAIR
                && ActionCatalog.fearHug(MaidAnimationData.activeAction(maid))) {
            maid.setYBodyRot(maid.getYHeadRot());
        }
        if (maid.tickCount % 15 != 0 || !MaidAnimationData.isActive(maid, "tailcircle")) return;
        maid.level().addParticle(ParticleTypes.HEART, maid.getRandomX(.75), maid.getRandomY(), maid.getRandomZ(.75), 0, .04, 0);
    }

    static Animation resolve(GeckoMaidEntity<?> model, String id) {
        if (id == null || id.isEmpty()) return null;
        var file = model.getAnimationFileLocation();
        if (file == null) return null;
        var data = GeckoLibCache.getInstance().getAnimations().get(file);
        return data == null ? null : data.animations().get(id);
    }

    public static boolean owns(AnimationController<?> controller, EntityMaid maid) {
        var track = PLAYING.get(controller);
        return track != null && track.owns(maid.getUUID(), controller.getCurrentAnimation());
    }

    public static double align(AnimationController<?> controller, double localTick) {
        var track = PLAYING.get(controller);
        return track == null ? localTick : track.align(controller, localTick);
    }

    public static void release(AnimationController<?> controller) {
        PLAYING.remove(controller);
        transition(controller, false);
        freeze(controller, false);
    }

    static void reload() {
        TRANSITIONS.forEach((controller, value) -> {
            if (controller.transitionLengthTicks == 0) controller.transitionLengthTicks = value;
        });
        SPEEDS.forEach((controller, value) -> {
            if (controller.getAnimationSpeed() == 0) controller.setAnimationSpeed(value);
        });
        TRANSITIONS.clear();
        SPEEDS.clear();
        PLAYING.clear();
    }

    private static void transition(AnimationController<?> controller, boolean instant) {
        if (instant) {
            TRANSITIONS.putIfAbsent(controller, controller.transitionLengthTicks);
            controller.transitionLengthTicks = 0;
        } else {
            Double original = TRANSITIONS.remove(controller);
            if (original != null && controller.transitionLengthTicks == 0) controller.transitionLengthTicks = original;
        }
    }

    private static void freeze(AnimationController<?> controller, boolean frozen) {
        if (frozen) {
            SPEEDS.putIfAbsent(controller, controller.getAnimationSpeed());
            controller.setAnimationSpeed(0);
        } else {
            Double original = SPEEDS.remove(controller);
            if (original != null) {
                if (controller.getAnimationSpeed() == 0) controller.setAnimationSpeed(original);
                controller.markNeedsReload();
            }
        }
    }

    public static boolean play(AnimationEvent<GeckoMaidEntity<?>> event, EntityMaid maid, String id, long start,
                               ILoopType loop, boolean instant, boolean frozen) {
        var controller = event.getController();
        var clip = resolve(event.getAnimatableEntity(), id);
        if (clip == null) {
            release(controller);
            return false;
        }
        var track = PLAYING.get(controller);
        if (track == null || !track.matches(maid.getUUID(), clip, start, loop)) {
            track = new GeckoTimeline(maid.getUUID(), clip, start, loop);
            PLAYING.put(controller, track);
            controller.markNeedsReload();
        }
        transition(controller, instant);
        freeze(controller, frozen);
        try {
            controller.setAnimation(new AnimationBuilder().addAnimation(id, loop));
            track.sample(maid.level().getGameTime(), event.getPartialTick(),
                    controller.getAnimationState() == AnimationState.TRANSITIONING);
            return true;
        } catch (RuntimeException error) {
            release(controller);
            throw error;
        }
    }

    public static boolean body(AnimationEvent<GeckoMaidEntity<?>> event, EntityMaid maid, BodyPlayback.Frame frame) {
        String id = frame.action();
        boolean once = frame.origin() == BodyPlayback.Origin.FACE_FEEDBACK || FaceInteractionEvent.feedbackActive(maid);
        var loop = ActionCatalog.has(id, ActionCatalog.Trait.HOLD_LAST) ? ILoopType.EDefaultLoopTypes.HOLD_ON_LAST_FRAME
                : !once && MaidAnimationData.isLoopingAction(id) ? ILoopType.EDefaultLoopTypes.LOOP : ILoopType.EDefaultLoopTypes.PLAY_ONCE;
        return play(event, maid, id, frame.start(), loop, once || ActionCatalog.has(id, ActionCatalog.Trait.INSTANT), false);
    }
}
