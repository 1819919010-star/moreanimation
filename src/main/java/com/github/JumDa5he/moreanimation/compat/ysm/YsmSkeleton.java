package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.EarTopology;
import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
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
    final Map<String, Object> named, normalized;
    final YsmTrackBindings tracks;
    private final Object[] identities;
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
        if (protectedBones == null) protectedBones = new ProtectedExpressionBones.Selection(named.keySet());
        return protectedBones;
    }

    YsmFaceLayout face(Object runtime) {
        if (face == null) face = YsmFaceLayout.resolve(this, runtime);
        return face;
    }

    static YsmSkeleton get(Object runtime, String skin) throws ReflectiveOperationException {
        Map<?, ?> current = (Map<?, ?>) YsmAccess.require().bones.invoke(runtime);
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

    boolean same(Map<?, ?> current) {
        if (source != current || current.size() != identities.length) return false;
        int i = 0;
        for (Object item : current.values()) if (identities[i++] != item) return false;
        return true;
    }

    private YsmSkeleton(String skin, Map<?, ?> current) throws ReflectiveOperationException {
        this.skin = skin;
        source = current;
        identities = current.values().toArray();
        var access = YsmAccess.require();
        Map<String, Object> names = new LinkedHashMap<>(), folded = new HashMap<>();
        for (Object bone : identities) {
            String actual = (String) access.name.invoke(bone);
            names.put(actual, bone);
            folded.putIfAbsent(actual.toLowerCase(Locale.ROOT), bone);
        }
        if (!folded.containsKey("mroot") && folded.containsKey("mallbody")) folded.put("mroot", folded.get("mallbody"));
        named = Collections.unmodifiableMap(names);
        normalized = Map.copyOf(folded);
        tracks = new YsmTrackBindings(named, normalized);
    }

    Map<String, GroomingYsm.Shape> geometry(Object runtime) {
        if (geometry != null) return geometry;
        geometry = Map.of();
        if (identities.length == 0) return geometry;
        try {
            var access = YsmAccess.require();
            Map<String, ILocationBone> poses = new HashMap<>();
            for (var entry : named.entrySet()) {
                if (access.locate.getDeclaringClass().isInstance(entry.getValue())) {
                    poses.put(entry.getKey(), (ILocationBone) access.locate.invoke(entry.getValue()));
                }
            }
            var matched = GroomingYsm.geometry(runtime, skin == null ? "" : skin, poses, identities[0]);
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
