package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.client.SackFaceOverlay;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.hand.client.FlickFall;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * 只覆盖已成功采样的通道。没有关键帧的部分继续使用原生姿态。
 */
record YsmClipPlayer(EntityMaid maid, YsmTrackBindings bindings, YsmPoseBuffer undo) {
    void body(String action, YsmAnimationClip clip, double elapsed, Set<String> missing) throws ReflectiveOperationException {
        double time = Math.max(0, elapsed);
        time = MaidAnimationData.isLoopingAction(maid, action) ? time % clip.length : Math.min(time, clip.length);
        apply(action, clip, time, missing, null, 1);
    }

    void face(String expression, YsmAnimationClip clip, double elapsed, Set<String> missing, float partial)
            throws ReflectiveOperationException {
        boolean afraid = "afraid".equals(expression);
        double time = MaidAnimationData.isOneShotExpression(expression)
                ? clip.time(elapsed) : Math.max(0, elapsed) % clip.length;
        apply(expression, clip, time, missing, exclusions(afraid),
                afraid ? MaidAnimationData.afraidFaceWeight(maid, partial) : 1);
    }

    private ToIntFunction<String> exclusions(boolean afraid) {
        boolean held = MaidAnimationData.liftFaceActive(maid);
        String action = MaidAnimationData.activeAction(maid);
        boolean layered = MaidAnimationData.isParallelAction(action);
        return bone -> {
            if (afraid && !SackFaceOverlay.BONES.contains(bone)
                    || held && !SackFaceOverlay.heldFaceBone(maid, bone)) return ProtectedExpressionBones.ALL;
            int mask = ProtectedExpressionBones.channels(maid, bone);
            return layered ? mask | ProtectedExpressionBones.actionChannels(action, bone) : mask;
        };
    }

    // 迷你模型把坐姿角度写在额外的 Leg 上。双腿进入自己的片段后，逐步交还这层旋转和位移。
    private void unfoldMiniLegs(YsmAccess access, float weight) throws ReflectiveOperationException {
        Object group = bindings.normalized("leg");
        if (group == null || weight == 0) return;
        var bind = access.bindRotation(group);
        for (int axis = 0; axis < 6; axis++) {
            float previous = access.read(group, axis);
            float target = axis < 3 ? bind.get(axis) : 0;
            if (previous == target) continue;
            undo.add(group, axis, previous);
            access.write(group, axis, Mth.lerp(weight, previous, target));
        }
    }

    private void apply(String id, YsmAnimationClip clip, double time, Set<String> missing,
                       ToIntFunction<String> excluded, float weight) throws ReflectiveOperationException {
        var context = new YsmKeyframeExpression.Context(time, maid.getHealth(), maid.getMaxHealth());
        YsmTrackBindings.Frame frame;
        try {
            frame = bindings.sample(clip, context, excluded, missing);
        } catch (IllegalArgumentException | ArithmeticException failure) {
            YsmClipLibrary.reject(id, failure);
            return;
        }
        try (frame) {
            var access = YsmAccess.pose();
            var action = ActionCatalog.CLIPS.get(id);
            // 踩尾动作和三个坐姿均自带下沉。已坐下时由原生坐姿提供高度，从站姿开始才使用片段的根骨高度。
            boolean seated = excluded == null && action != null && (action.source() == ActionCatalog.Source.TAIL_ACTIONS
                    ? maid.isMaidInSittingPose() : action.traits().contains(ActionCatalog.Trait.SEATED));
            boolean stepping = action != null && action.traits().contains(ActionCatalog.Trait.TAIL_STEP);
            boolean falling = "flick_fall".equals(id);
            float fold = falling && maid.isMaidInSittingPose() ? FlickFall.fold(time) : 1;
            if ((falling || stepping) && bindings.normalized("planeroot") != null) {
                if (maid.isMaidInSittingPose()) unfoldMiniLegs(access, fold);
                else if (maid.hurtTime > 0 || falling && time < .85) {
                    // 迷你模型的基础受击动作还会下压 Root，复位插值比 hurtTime 多几帧。
                    Object root = bindings.normalized("root");
                    if (root != null) {
                        float y = access.read(root, 4);
                        if (y < 0) {
                            undo.add(root, 4, y);
                            access.write(root, 4, 0);
                        }
                    }
                }
            }
            for (int i = 0; i < frame.size(); i++) {
                var track = frame.track(i);
                var channel = track.channel();
                if (stepping && !ProtectedExpressionBones.writesStepChannel(maid, channel.bone(), track.mask())) continue;
                Object bone = track.bone();
                Vector3f initial = channel.offset() == 0 ? access.bindRotation(bone) : null;
                boolean seat = seated && track.root() && channel.offset() == 3;
                boolean lowerBody = seat && "sit2".equals(id) && "allbody".equalsIgnoreCase(channel.bone());
                boolean bodyHeight = channel.offset() == 3 && "mallbody".equalsIgnoreCase(channel.bone());
                boolean stepHeight = seat && stepping && bodyHeight;
                for (int axis = 0; axis < 3; axis++) {
                    if (seat && axis == 1 && !lowerBody && !stepHeight) continue;
                    int component = channel.offset() + axis;
                    float previous = access.read(bone, component);
                    float value = frame.value(i, axis);
                    if (lowerBody && axis == 1) value += previous;
                    if (axis == 1 && bodyHeight) {
                        if (falling) {
                            float seatY = maid.isMaidInSittingPose() ? bindings.seatedHeight(access) : 0;
                            value = FlickFall.relativeDrop(value, seatY, FlickFall.scale(bindings.hipHeight(access)));
                        } else if (action != null && action.source() == ActionCatalog.Source.TAIL_ACTIONS) {
                            float hip = bindings.hipHeight(access);
                            value = TailStepTracks.height(id, value, hip);
                            if (stepHeight) {
                                // 原生坐姿已提供首帧高度。短腿骨架还要扣除 MRoot 或 PlaneRoot 垫高的差值。
                                float initialY = TailStepTracks.height(id, channel.initialValue(context, axis), hip);
                                float seatY = hip > 0 && hip < 14 ? bindings.seatedHeight(access) : initialY;
                                value += previous - (seatY < 0 ? Math.max(initialY, seatY) : initialY);
                            }
                        }
                    }
                    if (initial != null) {
                        value = initial.get(axis) + (float) Math.toRadians(value) * (axis == 2 ? 1 : -1);
                        if (axis == 1 && track.root() && "moresleep4".equals(id)) value -= (float) (Math.PI / 2);
                    }
                    if (fold < 1 && initial != null && FlickFall.leg(channel.bone())) {
                        value = Mth.lerp(fold, previous, value);
                        if (axis == 0) value += FlickFall.kneeLift(channel.bone(), previous, fold);
                    }
                    undo.add(bone, component, previous);
                    access.write(bone, component, weight < 1 ? Mth.lerp(weight, previous, value) : value);
                }
            }
        }
    }
}
