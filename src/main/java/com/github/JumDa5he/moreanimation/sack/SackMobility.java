package com.github.JumDa5he.moreanimation.sack;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.EarPullEvent;
import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.MaidInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.event.PettingSession;
import com.github.JumDa5he.moreanimation.compat.event.PrayEvent;
import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import com.github.JumDa5he.moreanimation.compat.event.TailDragInteractionEvent;
import com.github.JumDa5he.moreanimation.groom.AutoGroomRequest;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;

public final class SackMobility {
    private SackMobility() {
    }

    public static boolean prepare(EntityMaid maid, Player player) {
        if (!(maid.level() instanceof ServerLevel) || maid.isDeadOrDying() || maid.isRemoved()
                || PettingSession.controls(maid) || SustainedForceSessions.controlled(maid) || EarPullEvent.controls(maid) || PrayEvent.controls(maid))
            return false;
        if (AutoGroomRequest.controls(maid)) AutoGroomRequest.finish(maid, AutoGroomRequest.Result.SAFETY_CANCELLED);
        GroomingSession.cancel(maid);
        StandingHandEvent.cancel(maid, false);
        if (MaidAnimationData.isTailInteractionActive(maid)) TailDragInteractionEvent.stopForMaid(maid);
        if (MaidAnimationData.isFaceInteractionActive(maid)) FaceInteractionEvent.stopForMaid(maid);
        MaidInteractionEvent.cancelSessionsFor(maid);
        MaidInteractionEvent.finishBowForReaction(maid);
        if (!MaidAnimationData.activeAction(maid).isEmpty() && MaidAnimationData.activePriority(maid) < MaidAnimationData.PRIORITY_DEATH)
            MaidAnimationData.stop(maid);
        if (maid.isSleeping()) maid.stopSleeping();
        // 在袋中暂停移动即可，保留其他附属已有的非移动行为。
        maid.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        maid.getBrain().eraseMemory(MemoryModuleType.PATH);
        maid.getNavigation().stop();
        maid.getMoveControl().setWantedPosition(maid.getX(), maid.getY(), maid.getZ(), 0);
        maid.getLookControl().setLookAt(player);
        return true;
    }

    public static void look(EntityMaid maid) {
        if (!MaidSackState.of(maid).open()) return;
        var viewer = maid.getOwner();
        if (viewer != null && viewer.isAlive() && maid.distanceToSqr(viewer) <= 64) {
            maid.getLookControl().setLookAt(viewer, 25, 25);
            return;
        }
        var target = maid.getBrain().getMemory(MemoryModuleType.LOOK_TARGET).orElse(null);
        if (target != null && maid.position().distanceToSqr(target.currentPosition()) <= 64 && target.isVisibleBy(maid)) {
            maid.getLookControl().setLookAt(target.currentPosition());
        } else if ((maid.tickCount + maid.getId()) % 8 == 0) {
            var near = maid.level().getNearestPlayer(maid, 6);
            if (near != null) maid.getLookControl().setLookAt(near, 25, 25);
        }
    }
}
