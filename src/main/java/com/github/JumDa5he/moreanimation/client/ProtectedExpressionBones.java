package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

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

    private static long resources;

    public static long resourceGeneration() {
        return resources;
    }

    private record Scope(TailGroups.Layout tails, String action, AnimationTracks body, AnimationTracks face,
                         boolean interaction, boolean groom, boolean posed, boolean faceControl, boolean oneShot) {
    }

    private ProtectedExpressionBones() {
    }

    public static void gecko(EntityMaid maid, GeckoMaidEntity<?> model) {
        String action = MaidAnimationData.activeAction(maid);
        String face = MaidAnimationData.effectiveExpression(maid);
        var layout = model.getCurrentModel() == null ? null : GeckoTailAnchors.layout(model.getCurrentModel());
        prepare(maid, layout, action, AnimationTracks.of(GeckoPlayback.resolve(model, action)),
                AnimationTracks.of(GeckoPlayback.resolve(model, face)));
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
        if (ActionCatalog.has(action, ActionCatalog.Trait.TAIL_STEP))
            body = body.stepMask(TailGroups.stepBase(tails, TailStepClient.selected(maid)));
        SCOPES.put(maid, new Scope(tails, action, body, face, interaction, groom, groom && GroomingSession.posed(maid),
                head, head && MaidAnimationData.isOneShotExpression(MaidAnimationData.effectiveExpression(maid))));
    }

    public static boolean rotatesHead(GeckoMaidEntity<?> model, String action, String head) {
        return (AnimationTracks.of(GeckoPlayback.resolve(model, action)).channels(head) & ROTATION) != 0;
    }

    // 打喷嚏等表情也会转头。只看本帧绑定的通道，给正在控制头部的交互让位。
    public static boolean expressionRotatesHead(EntityMaid maid, String head) {
        Scope scope = SCOPES.get(maid);
        return scope != null && (scope.face.channels(head) & ROTATION) != 0
                && ((scope.body.channels(head) | channels(maid, head, scope)) & ROTATION) == 0;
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
        resources++;
        SCOPES.clear();
        GeckoTailAnchors.clear();
        GeckoPlayback.reload();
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
        if (mask == 0 || !scope.posed) return mask;
        // 互动不能截断作者在不同平行控制器中维护的形态缩放和界面显隐。
        return switch (bone.toLowerCase(Locale.ROOT)) {
            case "fox", "allbody", "mallbody", "background", "backgrounds", "background1", "gui" ->
                    mask | ROTATION | POSITION;
            default -> ALL;
        };
    }

    /** 每个已核验的骨架持有一份。只缓存固定动作的通道归属，分量值仍在当前帧读取。 */
    public static final class Selection {
        private final String[] names;
        private final int[] indices, masks;
        private final boolean[] rootAliases;
        private AnimationTracks cached;
        private int size;

        public Selection(Set<String> bones, java.util.function.Predicate<String> rootAlias) {
            names = bones.toArray(String[]::new);
            rootAliases = new boolean[names.length];
            for (int i = 0; i < names.length; i++) rootAliases[i] = rootAlias.test(names[i]);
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
                // 固定动作和临时动作沿用同一套 MRoot 兼容规则，真实同名骨存在时不扩展。
                if (rootAliases[i]) mask |= channels(maid, "MRoot", scope);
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

    public static boolean writesStepChannel(EntityMaid maid, String bone, int mask) {
        return (body(maid).channels(bone) & mask) != 0;
    }

    public static int actionChannels(String action, String bone) {
        return bone == null ? 0 : AnimationTracks.shared(action).channels(bone);
    }

    public static boolean contains(int mask, int channel) {
        return (mask & channel) != 0;
    }
}
