package com.github.JumDa5he.moreanimation.sack.client;

import com.github.JumDa5he.moreanimation.client.GeckoDrawDelegate;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 只读头部父链。原模型的眼睛、表情、耳朵等子骨仍交给原来的渲染器。
 */
public final class SackHeadProfile {
    private record NativePath(List<BedrockPart> chain) {
    }

    private record GeckoPath(Object revision, List<AnimatedGeoBone> chain) {
    }

    private static final Map<BedrockModel<?>, NativePath> NATIVE = new IdentityHashMap<>();
    private static final Map<AnimatedGeoModel, GeckoPath> GECKO = new IdentityHashMap<>();

    private SackHeadProfile() {
    }

    public static void clear() {
        NATIVE.clear();
        GECKO.clear();
        SackRender.clearFits();
    }

    public static <T> T head(Map<String, T> bones) {
        for (String key : List.of("Head", "head", "Head2", "AllHead", "mHead", "head_base", "头部", "頭部", "頭", "头")) {
            var bone = bones.get(key);
            if (bone != null) return bone;
        }
        return null;
    }

    public static boolean bedrock(BedrockModel<?> model, PoseStack stack, VertexConsumer buffer, int light, int overlay, int color) {
        if (!SackRender.ownsModel(model)) return false;
        SackRender.acknowledge();
        var profile = NATIVE.get(model);
        if (profile == null) {
            var chain = new ArrayList<BedrockPart>();
            for (var bone = head(model.getModelMap()); bone != null && chain.size() < 64 && !chain.contains(bone); bone = bone.parent)
                chain.add(bone);
            Collections.reverse(chain);
            profile = new NativePath(List.copyOf(chain));
            if (NATIVE.size() >= 48) NATIVE.clear();
            NATIVE.put(model, profile);
        }
        var chain = profile.chain;
        if (chain.isEmpty()) return true;
        stack.pushPose();
        try {
            var root = chain.get(0);
            for (int i = 0; i < chain.size() - 1; i++) {
                var part = chain.get(i);
                if (!part.visible) return true;
                part.translateAndRotateAndScale(stack);
                if (part == root) SackRender.pivot(stack, 0, 0, 0, false);
            }
            var head = chain.get(chain.size() - 1);
            stack.pushPose();
            head.translateAndRotateAndScale(stack);
            SackRender.pivot(stack, 0, 0, 0, true);
            stack.popPose();
            if (SackRender.open()) head.render(stack, buffer, light, overlay,
                    ((color >>> 16) & 255) / 255f, ((color >>> 8) & 255) / 255f,
                    (color & 255) / 255f, (color >>> 24) / 255f);
        } finally {
            stack.popPose();
        }
        return true;
    }

    public static boolean gecko(GeckoDrawDelegate renderer, AnimatedGeoModel model, AnimatedGeoBone root,
                                PoseStack stack, VertexConsumer buffer, int light, int overlay, float r, float g, float b, float a) {
        if (!SackRender.ownsModel(model) || root.geoBone().parent() != null) return false;
        SackRender.acknowledge();
        var profile = GECKO.get(model);
        if (profile == null || profile.revision != model.geoModel()) {
            var chain = new ArrayList<AnimatedGeoBone>();
            var bone = head(model.bones());
            if (bone == null && !model.headBones().isEmpty())
                bone = model.headBones().get(model.headBones().size() - 1);
            while (bone != null && chain.size() < 64 && !chain.contains(bone)) {
                chain.add(bone);
                var parent = bone.geoBone().parent();
                bone = parent == null ? null : model.bones().get(parent.name());
            }
            Collections.reverse(chain);
            profile = new GeckoPath(model.geoModel(), List.copyOf(chain));
            if (GECKO.size() >= 48) GECKO.clear();
            GECKO.put(model, profile);
        }
        var chain = profile.chain;
        if (chain.isEmpty() || chain.get(0) != root) return true;
        stack.pushPose();
        try {
            for (int i = 0; i < chain.size() - 1; i++) {
                var parent = chain.get(i);
                if (parent.childBonesAreHiddenToo() || RenderUtils.prepMatrixForBone(stack, parent)) return true;
                if (i == 0)
                    SackRender.pivot(stack, parent.getPivotX() / 16, parent.getPivotY() / 16, parent.getPivotZ() / 16, false);
            }
            var head = chain.get(chain.size() - 1);
            stack.pushPose();
            RenderUtils.prepMatrixForBone(stack, head);
            SackRender.pivot(stack, head.getPivotX() / 16, head.getPivotY() / 16, head.getPivotZ() / 16, true);
            stack.popPose();
            if (SackRender.open())
                renderer.moreanimation$drawOriginalBone(head, stack, buffer, light, overlay, r, g, b, a);
        } finally {
            stack.popPose();
        }
        return true;
    }
}
