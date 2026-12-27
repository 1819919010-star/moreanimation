package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmAccess;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;

/**
 * 只补充梳理的最后一层，不改变现有 YSM 动画桥恢复顺序。
 */
public final class GroomingYsm {
    private static Method entity, model, bones, name, locate, hidden, childrenHidden, bind;
    private static final Method[] SET = new Method[9];
    private static final Method[] GET = new Method[9];

    public record Shape(String name, String parent, Vector3f pivot, List<Vector3f[]> cubes) {
    }

    /**
     * 接触层按模型绑定一次，沿用梳理已经核对过的本地骨骼读写接口。
     */
    public record ContactAccess(Method pose, Method hidden, Method childrenHidden, Method[] setters) {
    }

    public static ContactAccess contactAccess() throws Exception {
        init();
        return new ContactAccess(locate, hidden, childrenHidden, Arrays.copyOf(SET, 6));
    }

    private static List<GeometryProfiles.Variant> profiles;

    private record Cached(String id, Map<String, ILocationBone> poses, Map<String, Shape> shapes) {
        boolean matches(String modelId, Map<String, ILocationBone> actual) {
            if (!id.equals(modelId) || poses.size() != actual.size()) return false;
            for (var entry : poses.entrySet()) if (actual.get(entry.getKey()) != entry.getValue()) return false;
            return true;
        }
    }

    private static final Map<Object, Cached> CACHE = new WeakHashMap<>();
    private static boolean failed;

    private static void init() throws Exception {
        if (entity != null) return;
        var access = YsmAccess.require();
        model = access.model;
        bones = access.bones;
        name = access.name;
        bind = access.bind;
        hidden = access.hidden;
        childrenHidden = access.childrenHidden;
        locate = access.locate;
        access.components(GET, SET);
        entity = access.entity;
    }

    private static void load() throws Exception {
        if (profiles != null) return;
        var resources = Minecraft.getInstance().getResourceManager();
        try (var reader = resources.openAsReader(ModResources.id("grooming_profiles.json"))) {
            profiles = GeometryProfiles.load(reader);
        } catch (Exception error) {
            profiles = List.of();
            org.apache.logging.log4j.LogManager.getLogger().warn("内置骨架资料不可用，仅使用当前可读模型", error);
        }
    }

    private static Map<String, Shape> readable(String id, Map<String, ILocationBone> actual) {
        // 玩家骨架可能没有女仆皮肤标识，此时只按骨骼匹配内置资料，避免构造空路径。
        if (id == null || id.isBlank()) return null;
        var mc = Minecraft.getInstance();
        for (String category : List.of("custom", "builtin")) {
            try {
                var model = YsmModelGeometry.local(category, id);
                var value = model == null ? null : model.select(actual);
                if (value != null) return value;
            } catch (Exception ignored) {/* 不可读的加密模型使用经过实际骨架核对的几何摘要。 */}
        }
        try {
            var idr = ResourceLocation.tryParse("yes_steve_model:builtin/" + id + "/models/main.json");
            if (idr != null) {
                var resource = mc.getResourceManager().getResource(idr);
                if (resource.isPresent()) try (var in = resource.get().open()) {
                    return YsmModelGeometry.read(in).select(actual);
                }
            }
        } catch (Exception ignored) {/* 没有真实几何时不在未知模型上猜刷点。 */}
        return null;
    }

    public static void restore(Object a) {
        GroomingGeometry.restore(a);
    }

    /**
     * 只读采样失败时让该后端沿用原安全降级，所有临时骨姿态仍在外层按相反顺序还原。
     */
    public static void captureFinal(Object animatable) {
        try {
            GroomingGeometry.captureFinal(animatable);
        } catch (RuntimeException | LinkageError ex) {
            if (!failed)
                org.apache.logging.log4j.LogManager.getLogger().warn("本次梳理表面采样失败，已保留原有动画桥", ex);
            failed = true;
        }
    }

    public static void clear() {
        profiles = null;
        CACHE.clear();
        YsmModelGeometry.clear();
        failed = false;
    }

    /**
     * 供模型绑定时只读核对局部父链，使用与完整骨架匹配相同的缓存。
     */
    public static Collection<Map<String, Shape>> referenceGeometries() throws Exception {
        load();
        return profiles.stream().map(GeometryProfiles.Variant::bones).toList();
    }

    /**
     * 仅复用经过当前骨架校验的几何资料，不启动梳毛或改变任何骨骼。
     */
    public static Map<String, Shape> geometry(Object runtime, String modelId, Map<String, ILocationBone> poses, Object revision) throws Exception {
        Cached cached = CACHE.get(runtime);
        if (cached != null && cached.matches(modelId, poses)) return cached.shapes;
        Map<String, Shape> profile = resolve(modelId, poses);
        if (CACHE.size() >= 64) CACHE.clear();
        CACHE.put(runtime, new Cached(modelId, Map.copyOf(poses), profile));
        return profile;
    }

    /**
     * 被子只借用已有几何解析，不建立梳毛会话，也不占用当前模型缓存。
     */
    public static Map<String, Shape> blanketGeometry(String modelId, Map<String, ILocationBone> poses) throws Exception {
        return resolve(modelId, poses);
    }

    private static Map<String, Shape> resolve(String modelId, Map<String, ILocationBone> poses) throws Exception {
        var profile = readable(modelId, poses);
        if (profile != null) return profile;
        load();
        return GeometryProfiles.select(profiles, modelId, poses);
    }

    public static void apply(Object a, PoseStack stack) {
        try {
            init();
            if (!(entity.invoke(a) instanceof EntityMaid m) || !GroomingSession.controls(m)) return;
            restore(a);
            Object runtime = model.invoke(a);
            if (runtime == null) return;
            Map<String, Object> actual = new HashMap<>();
            for (var b : ((Map<?, ?>) bones.invoke(runtime)).values()) actual.put((String) name.invoke(b), b);
            Map<String, ILocationBone> poses = new TreeMap<>();
            for (var e : actual.entrySet()) poses.put(e.getKey(), (ILocationBone) locate.invoke(e.getValue()));
            Object revision = actual.values().stream().findFirst().orElse(runtime);
            Map<String, Shape> profile = geometry(runtime, m.getYsmModelId(), poses, revision);
            if (profile == null) {
                if (EffectRenderContext.mainEntity(m)) GroomingClient.unsupported(m);
                return;
            }
            Map<String, GroomingGeometry.Bone> mapped = new TreeMap<>();
            for (var shape : profile.values()) {
                Object raw = actual.get(shape.name);
                if (raw == null) {
                    if (EffectRenderContext.mainEntity(m)) GroomingClient.unsupported(m);
                    return;
                }
                ILocationBone pose = (ILocationBone) locate.invoke(raw);
                if (shape.pivot.distance(new Vector3f(pose.getPivotX(), pose.getPivotY(), pose.getPivotZ())) > .04) {
                    if (EffectRenderContext.mainEntity(m)) GroomingClient.unsupported(m);
                    return;
                }
                boolean visible = !(Boolean) hidden.invoke(raw), children = !(Boolean) childrenHidden.invoke(raw);
                mapped.put(shape.name, new GroomingGeometry.Bone() {
                    public String name() {
                        return shape.name;
                    }

                    public String parent() {
                        return shape.parent;
                    }

                    public ILocationBone pose() {
                        try {
                            return (ILocationBone) locate.invoke(raw);
                        } catch (ReflectiveOperationException ex) {
                            throw new IllegalStateException(ex);
                        }
                    }

                    public List<Vector3f[]> cubes() {
                        return shape.cubes;
                    }

                    public boolean visible() {
                        return visible;
                    }

                    public boolean childrenVisible() {
                        return children;
                    }

                    public void rotation(Vector3f v) {
                        try {
                            for (int i = 0; i < 3; i++) SET[i].invoke(raw, v.get(i));
                        } catch (ReflectiveOperationException ex) {
                            throw new IllegalStateException(ex);
                        }
                    }

                    public Vector3f bind() {
                        try {
                            return new Vector3f((Vector3f) bind.invoke(raw));
                        } catch (ReflectiveOperationException ex) {
                            throw new IllegalStateException(ex);
                        }
                    }

                    public float[] snapshot() {
                        try {
                            float[] v = new float[9];
                            for (int i = 0; i < 9; i++) v[i] = (Float) GET[i].invoke(raw);
                            return v;
                        } catch (ReflectiveOperationException ex) {
                            throw new IllegalStateException(ex);
                        }
                    }

                    public void apply(float[] v) {
                        try {
                            for (int i = 0; i < 9; i++) SET[i].invoke(raw, v[i]);
                        } catch (ReflectiveOperationException ex) {
                            throw new IllegalStateException(ex);
                        }
                    }
                });
            }
            GroomingGeometry.apply(m, a, mapped, stack);
        } catch (Exception | LinkageError ex) {
            restore(a);
            if (!failed)
                org.apache.logging.log4j.LogManager.getLogger().warn("本次梳理模型适配失败，未停用原有动画桥", ex);
            failed = true;
        }
    }
}
