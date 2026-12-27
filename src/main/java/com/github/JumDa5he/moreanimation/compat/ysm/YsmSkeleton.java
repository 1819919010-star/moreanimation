package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.EarTopology;
import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import it.unimi.dsi.fastutil.ints.Int2ReferenceMap;
import org.apache.logging.log4j.LogManager;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 索引不保存玩家或世界。骨骼表中的任一实例被替换，即重新核对名称和拓扑。
 */
final class YsmSkeleton {
    private static final Map<Object, YsmSkeleton> CACHE = new LinkedHashMap<>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Object, YsmSkeleton> entry) {
            return size() > 64;
        }
    };

    private final String skin;
    final Map<?, ?> source;
    final Map<String, Object> named;
    final YsmTrackBindings tracks;
    private final Revision revision;
    private Map<String, GroomingYsm.Shape> geometry;
    private Map<String, EarTopology.Part> ears;
    private YsmFaceLayout face;
    private TailGroups.Layout tails;
    private ProtectedExpressionBones.Selection protectedBones;
    YsmStandingHandPose.Arms playerArms;
    final YsmStepLeg[] legs = new YsmStepLeg[2];

    /** 实例、骨骼表、皮肤或资源重载改变都会重建此骨架，复用已经校验过的尾链。 */
    TailGroups.Layout tails(Object runtime) {
        if (tails == null) tails = YsmTailAnchors.layout(runtime, named);
        return tails;
    }

    ProtectedExpressionBones.Selection protectedBones() {
        if (protectedBones == null) protectedBones = new ProtectedExpressionBones.Selection(named.keySet(), this::rootAlias);
        return protectedBones;
    }

    YsmFaceLayout face(Object runtime) {
        if (face == null) face = YsmFaceLayout.resolve(this, runtime);
        return face;
    }

    static YsmSkeleton get(Object runtime, String skin) throws ReflectiveOperationException {
        var current = YsmAccess.skeleton().boneMap(runtime);
        if (current == null || current.size() > 8192) throw new IllegalArgumentException("YSM 骨架表不可用");
        var cached = CACHE.get(runtime);
        if (cached == null || !Objects.equals(skin, cached.skin) || !cached.same(current)) {
            cached = new YsmSkeleton(skin, current);
            CACHE.put(runtime, cached);
        }
        return cached;
    }

    static void clear() {
        CACHE.clear();
    }

    boolean same(Int2ReferenceMap<?> current) {
        return source == current && revision.matches(current);
    }

    /** 保留每个原始键和骨骼实例，模型只换了一根骨也需要重绑。检查时不分配迭代器或装箱整数。 */
    static final class Revision {
        private final int[] keys;
        private final Object[] identities;

        Revision(Int2ReferenceMap<?> source) {
            keys = source.keySet().toIntArray();
            identities = new Object[keys.length];
            for (int i = 0; i < keys.length; i++) identities[i] = source.get(keys[i]);
        }

        boolean matches(Int2ReferenceMap<?> current) {
            if (current.size() != keys.length) return false;
            for (int i = 0; i < keys.length; i++)
                if (current.get(keys[i]) != identities[i]) return false;
            return true;
        }
    }

    private YsmSkeleton(String skin, Int2ReferenceMap<?> current) throws ReflectiveOperationException {
        this.skin = skin;
        source = current;
        revision = new Revision(current);
        var access = YsmAccess.skeleton();
        Map<String, Object> names = new LinkedHashMap<>(), folded = new HashMap<>();
        for (Object bone : revision.identities) {
            String actual = access.boneName(bone);
            names.put(actual, bone);
            folded.putIfAbsent(actual.toLowerCase(Locale.ROOT), bone);
        }
        named = Collections.unmodifiableMap(names);
        tracks = new YsmTrackBindings(named, Map.copyOf(folded));
    }

    boolean rootAlias(String name) {
        // 仅在原生骨架确实缺少 MRoot 时，复用绑定器已经认可的 MAllBody。
        return tracks.rootAlias(name);
    }

    Map<String, GroomingYsm.Shape> geometry(Object runtime) {
        if (geometry != null) return geometry;
        geometry = Map.of();
        if (revision.identities.length == 0) return geometry;
        try {
            var access = YsmAccess.require();
            Map<String, ILocationBone> poses = new HashMap<>();
            for (var entry : named.entrySet()) {
                if (access.locate.getDeclaringClass().isInstance(entry.getValue())) {
                    if (access.locate.invoke(entry.getValue()) instanceof ILocationBone pose)
                        poses.put(entry.getKey(), pose);
                }
            }
            var matched = GroomingYsm.geometry(runtime, skin == null ? "" : skin, poses, revision.identities[0]);
            if (matched != null) geometry = matched;
        } catch (Exception | LinkageError error) {
            LogManager.getLogger().debug("无法核对当前 YSM 骨架的父子关系 {}", skin, error);
        }
        return geometry;
    }

    Map<String, EarTopology.Part> ears(Object runtime) {
        if (ears == null) {
            var parents = new LinkedHashMap<String, String>();
            for (var item : geometry(runtime).values()) parents.put(item.name(), item.parent());
            ears = EarTopology.resolve(parents);
        }
        return ears;
    }
}
