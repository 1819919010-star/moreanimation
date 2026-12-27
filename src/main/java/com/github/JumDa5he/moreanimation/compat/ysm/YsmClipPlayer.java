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
            var access = YsmAccess.require();
            var action = ActionCatalog.CLIPS.get(id);
            // 踩尾动作和三个坐姿均自带下沉。已坐下时由原生坐姿提供高度，从站姿开始才使用片段的根骨高度。
            boolean seated = excluded == null && action != null && (action.source() == ActionCatalog.Source.TAIL_ACTIONS
                    ? maid.isMaidInSittingPose() : action.traits().contains(ActionCatalog.Trait.SEATED));
            boolean seatedFall = "flick_fall".equals(id) && maid.isMaidInSittingPose();
            for (int i = 0; i < frame.size(); i++) {
                var track = frame.track(i);
                var channel = track.channel();
                Object bone = track.bone();
                Vector3f initial = channel.offset() == 0 ? (Vector3f) access.bind.invoke(bone) : null;
                boolean seat = seated && track.root() && channel.offset() == 3;
                boolean lowerBody = seat && "sit2".equals(id) && "allbody".equalsIgnoreCase(channel.bone());
                boolean stepHeight = seat && action.traits().contains(ActionCatalog.Trait.TAIL_STEP)
                        && "mallbody".equalsIgnoreCase(channel.bone());
                for (int axis = 0; axis < 3; axis++) {
                    if (seat && axis == 1 && !lowerBody && !stepHeight) continue;
                    int component = channel.offset() + axis;
                    float previous = access.read(bone, component);
                    float value = frame.value(i, axis);
                    if (lowerBody && axis == 1) value += previous;
                    // 只去掉首帧已由坐姿提供的高度，拉扯和转身起伏仍沿原来的曲线走。
                    if (stepHeight && axis == 1) value += previous - channel.initialValue(context, axis);
                    if (seatedFall && axis == 1 && channel.offset() == 3 && "MAllbody".equalsIgnoreCase(channel.bone())) {
                        // 酒狐坐姿的 Root 与反向的 AllBody2 已经提供坐高，不再叠一次完整下落。
                        Object root = bindings.bone("Root"), body = bindings.bone("AllBody2");
                        float seatY = (root == null ? 0 : access.read(root, 4)) - (body == null ? 0 : access.read(body, 4));
                        value = FlickFall.relativeDrop(value, seatY);
                    }
                    if (initial != null) {
                        value = initial.get(axis) + (float) Math.toRadians(value) * (axis == 2 ? 1 : -1);
                        if (axis == 1 && track.root() && "moresleep4".equals(id)) value -= (float) (Math.PI / 2);
                    }
                    undo.add(bone, component, previous);
                    access.write(bone, component, weight < 1 ? Mth.lerp(weight, previous, value) : value);
                }
            }
        }
    }
}
