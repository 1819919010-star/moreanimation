package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 形态只接管两套真实几何的显隐。保留模型原生平行控制器及其特效、表情和持物轨道。
 */
public final class GeckoForm {
    private static final Set<String> HUMAN = Set.of("AllBody", "MAllBody", "MAllbody");
    private static final Map<AnimatedGeoModel, Branches> CACHE = new WeakHashMap<>();
    private static final Map<EntityMaid, View> VIEWS = new WeakHashMap<>();

    private record View(String skin, boolean capable, boolean fox) {
    }

    private record Scale(AnimatedGeoBone bone, float x, float y, float z) {
        Scale(AnimatedGeoBone bone) {
            this(bone, bone.getScaleX(), bone.getScaleY(), bone.getScaleZ());
        }

        void restore() {
            bone.setScale(x, y, z);
        }
    }

    private record Branches(List<AnimatedGeoBone> human, AnimatedGeoBone fox, List<Scale> saved) {
        boolean capable() {
            return !human.isEmpty() && fox != null;
        }

        void restore() {
            saved.forEach(Scale::restore);
            saved.clear();
        }

        void select(AnimatedGeoBone bone, boolean show) {
            if (show == visible(bone)) return;
            saved.add(new Scale(bone));
            float scale = show ? 1 : 0;
            bone.setScale(scale, scale, scale);
        }
    }

    private GeckoForm() {
    }

    private static Branches scan(AnimatedGeoModel model) {
        List<AnimatedGeoBone> humans = new ArrayList<>();
        List<AnimatedGeoBone> foxes = new ArrayList<>();
        for (var root : model.topLevelBones()) collect(root, humans, foxes, false, false);
        return new Branches(List.copyOf(humans), foxes.size() == 1 ? foxes.get(0) : null, new ArrayList<>());
    }

    private static void collect(AnimatedGeoBone bone, List<AnimatedGeoBone> humans, List<AnimatedGeoBone> foxes,
                                boolean humanParent, boolean foxParent) {
        boolean human = HUMAN.contains(bone.getName());
        boolean fox = "FOX".equals(bone.getName());
        if (human && !foxParent && geometry(bone)) humans.add(bone);
        if (fox && !humanParent && geometry(bone)) foxes.add(bone);
        for (var child : bone.children()) collect(child, humans, foxes, humanParent || human, foxParent || fox);
    }

    private static boolean geometry(AnimatedGeoBone bone) {
        if (bone.geoBone().cubes().getCubeCount() > 0) return true;
        for (var child : bone.children()) if (geometry(child)) return true;
        return false;
    }

    private static boolean visible(AnimatedGeoBone b) {
        return !b.isHidden() && Math.abs(b.getScaleX()) > .0001f
                && Math.abs(b.getScaleY()) > .0001f && Math.abs(b.getScaleZ()) > .0001f;
    }

    private static boolean hasVisibleGeometry(AnimatedGeoBone b) {
        if (!visible(b)) return false;
        if (!b.cubesAreHidden() && b.geoBone().cubes().getCubeCount() > 0) return true;
        if (!b.childBonesAreHiddenToo()) for (var child : b.children()) if (hasVisibleGeometry(child)) return true;
        return false;
    }

    public static void apply(EntityMaid maid, AnimatedGeoModel model) {
        Branches parts = CACHE.computeIfAbsent(model, GeckoForm::scan);
        parts.restore();
        boolean capable = parts.capable();
        boolean fox = false;
        if (capable) {
            if (MaidAnimationData.shouldForceFox(maid)) {
                parts.select(parts.fox, true);
                if (hasVisibleGeometry(parts.fox)) {
                    for (var human : parts.human) parts.select(human, false);
                } else parts.restore();
            } else if (MaidAnimationData.shouldForceHuman(maid)) {
                for (var human : parts.human) parts.select(human, true);
                if (parts.human.stream().anyMatch(GeckoForm::hasVisibleGeometry)) parts.select(parts.fox, false);
                else parts.restore();
            }
            fox = visible(parts.fox) && parts.human.stream().noneMatch(GeckoForm::visible);
        }
        View old = VIEWS.get(maid);
        if (old == null || !Objects.equals(old.skin, maid.getModelId()) || old.capable != capable || old.fox != fox) {
            VIEWS.put(maid, new View(maid.getModelId(), capable, fox));
        }
    }

    public static void restore(AnimatedGeoModel model) {
        var parts = CACHE.get(model);
        if (parts != null) parts.restore();
    }

    public static boolean foxVisible(EntityMaid maid) {
        View view = VIEWS.get(maid);
        return view != null && view.fox && !maid.isYsmModel() && Objects.equals(maid.getModelId(), view.skin);
    }

    public static boolean unavailable(EntityMaid maid) {
        if (maid == null) return false;
        View view = VIEWS.get(maid);
        return maid.isYsmModel() || view != null && Objects.equals(maid.getModelId(), view.skin) && !view.capable;
    }

    public static void clear() {
        CACHE.values().forEach(Branches::restore);
        CACHE.clear();
        VIEWS.clear();
    }
}
