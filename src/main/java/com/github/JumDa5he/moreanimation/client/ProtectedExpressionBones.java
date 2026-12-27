package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.resource.GeckoLibCache;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 按当前后端和选定尾链记录局部保护范围，切换模型时整份替换。
 */
public final class ProtectedExpressionBones {
    public static final int ROTATION = 1, POSITION = 2, SCALE = 4, ALL = 7;
    private static final Set<String> HEAD = Set.of("head", "mhead", "allhead", "head2");
    private static final Map<EntityMaid, Scope> SCOPES = new WeakHashMap<>();

    private record Scope(TailGroups.Layout tails, String action, AnimationTracks body, AnimationTracks face,
                         boolean interaction, boolean groom, boolean posed, boolean faceControl, boolean oneShot) {
    }

    private ProtectedExpressionBones() {
    }

    public static void gecko(EntityMaid maid, GeckoMaidEntity<?> model) {
        var file = model.getAnimationFileLocation();
        var clips = file == null ? null : GeckoLibCache.getInstance().getAnimations().get(file);
        String action = MaidAnimationData.activeAction(maid);
        String face = MaidAnimationData.effectiveExpression(maid);
        var layout = model.getCurrentModel() == null ? null : GeckoTailAnchors.layout(model.getCurrentModel());
        prepare(maid, layout, action, clips == null ? AnimationTracks.EMPTY : AnimationTracks.of(clips.animations().get(action)),
                clips == null ? AnimationTracks.EMPTY : AnimationTracks.of(clips.animations().get(face)));
    }

    public static void ysm(EntityMaid maid, TailGroups.Layout tails) {
        String action = MaidAnimationData.activeAction(maid);
        prepare(maid, tails, action, AnimationTracks.shared(action), AnimationTracks.shared(MaidAnimationData.effectiveExpression(maid)));
    }

    private static void prepare(EntityMaid maid, TailGroups.Layout tails, String action,
                                AnimationTracks body, AnimationTracks face) {
        boolean groom = GroomingSession.controls(maid);
        boolean interaction = groom || InteractionAnimationGuard.protectedMaid(maid) || FaceInteractionEvent.feedbackActive(maid);
        boolean head = FaceInteractionState.faceOperationActive(maid.getId());
        if (!interaction && !head && action.isEmpty() && face == AnimationTracks.EMPTY) {
            SCOPES.remove(maid);
            return;
        }
        SCOPES.put(maid, new Scope(tails, action, body, face, interaction, groom, groom && GroomingSession.posed(maid),
                head, head && MaidAnimationData.isOneShotExpression(MaidAnimationData.effectiveExpression(maid))));
    }

    static AnimationTracks body(EntityMaid maid) {
        var scope = SCOPES.get(maid);
        return scope == null ? AnimationTracks.EMPTY : scope.body;
    }

    static AnimationTracks expression(EntityMaid maid) {
        var scope = SCOPES.get(maid);
        return scope == null ? AnimationTracks.EMPTY : scope.face;
    }

    public static void reload() {
        SCOPES.clear();
        AnimationTracks.clear();
        GeckoForm.clear();
        GeckoFacePose.clear();
        InteractionBoneSnapshot.clear();
        LeanLookGaze.reload();
    }

    public static boolean owns(EntityMaid maid, String bone) {
        return channels(maid, bone) != 0;
    }

    public static int channels(EntityMaid maid, String bone) {
        return channels(maid, bone, SCOPES.get(maid));
    }

    private static int channels(EntityMaid maid, String bone, Scope scope) {
        if (scope == null || bone == null || !(scope.interaction || scope.faceControl)) return 0;
        int mask = 0;
        if (scope.faceControl) {
            String n = bone.toLowerCase(Locale.ROOT).replace("_", "");
            if (HEAD.contains(n) || scope.oneShot && "upperbody".equals(n)) mask |= ROTATION | POSITION;
            if (FaceInteractionState.ownsEar(maid.getId(), FaceInteractionState.earSide(bone))) mask |= ALL;
        }
        if (scope.tails != null) {
            var binding = scope.tails.bindings().get(bone);
            if (binding != null) {
                if (scope.groom) mask |= ALL;
                else if (TailInteractionState.ownsTailForCollision(maid.getId(), binding.tailId())) mask |= ROTATION;
            }
        }
        if (scope.interaction && !scope.action.isEmpty()) mask |= scope.body.channels(bone);
        return mask != 0 && scope.posed ? ALL : mask;
    }

    /** 每个已核验的骨架持有一份。只缓存固定动作的通道归属，分量值仍在当前帧读取。 */
    public static final class Selection {
        private final String[] names;
        private final int[] indices, masks;
        private AnimationTracks cached;
        private int size;

        public Selection(Set<String> bones) {
            names = bones.toArray(String[]::new);
            indices = new int[names.length];
            masks = new int[names.length];
        }

        public int prepare(EntityMaid maid) {
            var scope = SCOPES.get(maid);
            if (scope == null || !(scope.interaction || scope.faceControl)) return 0;
            boolean fixed = !scope.faceControl && !scope.groom && !scope.action.isEmpty()
                    && (scope.tails == null || !TailInteractionState.mayOwnTail(maid.getId()));
            if (fixed && cached == scope.body) return size;
            cached = null;
            size = 0;
            for (int i = 0; i < names.length; i++) {
                int mask = channels(maid, names[i], scope);
                if (mask == 0) continue;
                indices[size] = i;
                masks[size++] = mask;
            }
            if (fixed) cached = scope.body;
            return size;
        }

        public String name(int index) { return names[indices[index]]; }
        public int mask(int index) { return masks[index]; }
    }

    public static int actionChannels(String action, String bone) {
        return bone == null ? 0 : AnimationTracks.shared(action).channels(bone);
    }

    public static boolean contains(int mask, int channel) {
        return (mask & channel) != 0;
    }
}
