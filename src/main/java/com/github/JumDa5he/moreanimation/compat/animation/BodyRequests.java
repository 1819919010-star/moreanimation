package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidAmbientReactionEvent;
import com.github.JumDa5he.moreanimation.compat.event.ThunderSleepEvent;
import com.github.JumDa5he.moreanimation.groom.AutoGroomRequest;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;

import java.util.UUID;

import static com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData.*;

/**
 * 校验不能产生气泡、修改冷却、退出梳毛或广播。双方都通过后先写入完整状态，再向追踪者发布。
 */
public final class BodyRequests {
    public record Request(String action, int ticks, int priority, boolean lock, BodyPlayback.Origin origin) {
    }

    private record Decision(BodyPlayback.Frame frame, boolean cancelWaiting) {
    }

    private BodyRequests() {
    }

    private static Decision check(EntityMaid maid, Request request) {
        String action = request.action();
        int priority = request.priority();
        boolean death = priority >= PRIORITY_DEATH;
        if (action == null || action.isEmpty() || request.ticks() <= 0 || !(maid.level() instanceof ServerLevel)
                || maid.isRemoved() || !death && !maid.isAlive()) return null;
        if (!death && CutePatchGrab.active(maid)) return null;
        if (isInjuryPose(action) && hasAttackWorkOrTarget(maid)) return null;
        if (KneelRetchActions.isAction(action) && isActive(maid, action)) return null;
        if (!death && MaidAmbientReactionEvent.blocksBodyRequest(maid, action, priority)) return null;
        if (ThunderSleepEvent.isActive(maid) && !"thunder_curl_sleep".equals(action) && priority < PRIORITY_INJURED)
            return null;
        if (FaceInteractionEvent.feedbackActive(maid) && !FaceInteractionEvent.CRY_FEEDBACK_ACTION.equals(action)
                && priority <= 80) return null;
        if (maid.isSleeping() && !isAllowedWhileSleeping(action)) return null;
        boolean groom = GroomingSession.ACTION.equals(action);
        boolean cancelWaiting = !groom && priority >= PRIORITY_INJURED && AutoGroomRequest.controls(maid)
                && InteractionAnimationGuard.type(maid) == InteractionAnimationGuard.Kind.GROOM_WAITING;
        if (!cancelWaiting) {
            if (!InteractionAnimationGuard.permitsBody(maid, action, priority)) return null;
            if (!groom && !death && GroomingSession.controls(maid)) return null;
        }
        var active = BodyPlayback.current(maid);
        if (active != null && active.priority() > priority && !death
                && !(cancelWaiting && active.action().equals(GroomingSession.ACTION))
                && !(active.origin() == BodyPlayback.Origin.CONTINUOUS && request.origin() == BodyPlayback.Origin.CONTINUOUS)
                && !MaidAmbientReactionEvent.canReplaceOrdinary(maid, action, priority)) return null;
        var origin = request.origin();
        UUID token = cancelWaiting || death ? null : InteractionAnimationGuard.session(maid);
        if (death) origin = BodyPlayback.Origin.DEATH;
        else if (FaceInteractionEvent.CRY_FEEDBACK_ACTION.equals(action) && FaceInteractionEvent.feedbackActive(maid)) {
            origin = BodyPlayback.Origin.FACE_FEEDBACK;
            token = null;
        } else if (token != null) origin = BodyPlayback.Origin.SESSION;
        return new Decision(new BodyPlayback.Frame(action, maid.level().getGameTime(), request.ticks(),
                priority, request.lock(), origin, token), cancelWaiting);
    }

    public static boolean submit(EntityMaid maid, Request request) {
        Decision decision = check(maid, request);
        if (decision == null) return false;
        if (decision.cancelWaiting()) AutoGroomRequest.cancel((ServerLevel) maid.level(), maid.getUUID());
        BodyPlayback.install(maid, decision.frame());
        BodyPlayback.publish(maid);
        return true;
    }

    public static boolean pair(EntityMaid first, String action, int ticks, EntityMaid second,
                               String reaction, int reactionTicks, UUID token) {
        if (first == second || first.level() != second.level() || !token.equals(InteractionAnimationGuard.session(first))
                || !token.equals(InteractionAnimationGuard.session(second))) return false;
        Decision a = check(first, new Request(action, ticks, PRIORITY_INTERACTION, true, BodyPlayback.Origin.SESSION));
        Decision b = check(second, new Request(reaction, reactionTicks, PRIORITY_INTERACTION, true, BodyPlayback.Origin.SESSION));
        if (a == null || b == null) return false;
        BodyPlayback.install(first, a.frame());
        BodyPlayback.install(second, b.frame());
        BodyPlayback.publish(first);
        BodyPlayback.publish(second);
        return true;
    }
}
