package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.render.BoneGeometry;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.*;

public final class GeckoTailAnchors {
    private record Index(TailGroups.Layout layout, Set<String> visibleParts) {
    }

    private static final Map<AnimatedGeoModel, Index> CACHE = new WeakHashMap<>();

    public static void clear() {
        CACHE.clear();
    }

    public static TailGroups.Layout layout(AnimatedGeoModel model) {
        return index(model).layout;
    }

    private static Index index(AnimatedGeoModel model) {
        return CACHE.computeIfAbsent(model, m -> {
            List<TailGroups.Node> nodes = new ArrayList<>();
            for (var b : m.topLevelBones()) describe(b, nodes);
            var layout = TailGroups.build(nodes);
            var parts = new HashSet<String>();
            for (var group : layout.groups()) parts.addAll(group.chain());
            return new Index(layout, Set.copyOf(parts));
        });
    }

    private static void describe(AnimatedGeoBone b, List<TailGroups.Node> nodes) {
        var parent = b.geoBone().parent();
        nodes.add(new TailGroups.Node(b.getName(), parent == null ? "" : parent.name(), b.geoBone().cubes().getCubeCount() > 0));
        for (var child : b.children()) describe(child, nodes);
    }

    public static void capture(int id, AnimatedGeoModel model, Object texture, PoseStack original) {
        if (!EffectRenderContext.mainMaid(id) || !TailInteractionState.wantsAnchors(id) || model == null) return;
        Map<String, List<Vector3f>> parts = new HashMap<>();
        Map<String, Matrix4f> parents = new HashMap<>();
        var index = index(model);
        PoseStack stack = new PoseStack();
        stack.last().pose().set(original.last().pose());
        for (var b : model.topLevelBones()) visit(b, stack, parts, parents, index.visibleParts);
        TailHitProjection.capture(id, new TailHitProjection.ModelKey(model, texture), index.layout, parts, parents);
    }

    private static void visit(AnimatedGeoBone b, PoseStack stack, Map<String, List<Vector3f>> parts,
                              Map<String, Matrix4f> parents, Set<String> needed) {
        if (Math.abs(b.getScaleX() * b.getScaleY() * b.getScaleZ()) < 1e-8f) return;
        if (needed.contains(b.getName())) parents.put(b.getName(), new Matrix4f(stack.last().pose()));
        stack.pushPose();
        RenderUtils.prepMatrixForBone(stack, b);
        if (needed.contains(b.getName()) && !b.isHidden() && !b.cubesAreHidden()) {
            var mesh = b.geoBone().cubes();
            List<Vector3f> points = new ArrayList<>();
            for (int i = 0; i < mesh.getCubeCount(); i++)
                for (int k = 0; k < 8; k++) {
                    Vector3f p = BoneGeometry.corner(mesh, i, k, new Vector3f());
                    points.add(stack.last().pose().transformPosition(p));
                }
            if (!points.isEmpty()) parts.put(b.getName(), points);
        }
        if (!b.childBonesAreHiddenToo()) for (var child : b.children()) visit(child, stack, parts, parents, needed);
        stack.popPose();
    }
}
