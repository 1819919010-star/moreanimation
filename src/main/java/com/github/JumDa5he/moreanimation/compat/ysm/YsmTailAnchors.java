package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.client.TailHitProjection;
import com.github.JumDa5he.moreanimation.client.TailInteractionState;
import com.github.JumDa5he.moreanimation.collision.client.CollisionTailRig;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManager;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

public final class YsmTailAnchors {
    private record Bone(String name, String parent, Vector3f pivot, List<Vector3f> corners) {
    }

    record Profile(Map<String, Bone> bones, TailGroups.Layout layout, int tailCount) {
    }

    private static final TailGroups.Layout EMPTY = new TailGroups.Layout(List.of(), Map.of());

    private record Cached(int identity, Optional<Profile> profile) {
    }

    private static final Map<Object, Cached> CACHE = new WeakHashMap<>();
    private static List<Profile> profiles;
    private static Method entity, model, locate, hidden, childrenHidden;
    private static boolean failed;

    public static void clear() {
        CACHE.clear();
        profiles = null;
        failed = false;
    }

    private static void initialize() throws ReflectiveOperationException {
        if (entity != null) return;
        var access = YsmAccess.require();
        model = access.model;
        hidden = access.hidden;
        childrenHidden = access.childrenHidden;
        locate = access.locate;
        entity = access.entity;
    }

    private static Vector3f vector(JsonArray a) {
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
    }

    private static void load() throws java.io.IOException {
        // 重载监听器收到的资源视图可能与客户端外层管理器不同。以重载提交为界，只在预读失败时回退。
        if (profiles == null) install(read(Minecraft.getInstance().getResourceManager()));
    }

    static void install(List<Profile> loaded) {
        clear();
        profiles = loaded;
    }

    static List<Profile> read(ResourceManager manager) throws java.io.IOException {
        List<Profile> loaded = new ArrayList<>();

        try (var reader = manager.openAsReader(ModResources.id("tail_profiles.json"))) {
            for (var item : JsonParser.parseReader(reader).getAsJsonArray()) {
                Map<String, Bone> mapped = new LinkedHashMap<>();
                List<TailGroups.Node> nodes = new ArrayList<>();
                for (var element : item.getAsJsonObject().getAsJsonArray("bones")) {
                    var o = element.getAsJsonObject();
                    String n = o.get("name").getAsString(), p = o.get("parent").getAsString();
                    List<Vector3f> points = new ArrayList<>();
                    for (var v : o.getAsJsonArray("corners")) points.add(vector(v.getAsJsonArray()));
                    mapped.put(n, new Bone(n, p, vector(o.getAsJsonArray("pivot")), List.copyOf(points)));
                    nodes.add(new TailGroups.Node(n, p, !points.isEmpty()));
                }
                var layout = TailGroups.build(nodes);
                loaded.add(new Profile(Map.copyOf(mapped), layout, tailCount(layout.bindings().keySet())));
            }
        }
        return List.copyOf(loaded);
    }

    public static TailGroups.Layout layout(Object runtime, Map<String, Object> actual) {
        Profile p = profile(runtime, actual);
        return p == null ? EMPTY : p.layout;
    }

    /**
     * 只在真实模型的骨名、枢轴均匹配时绑定；沿用现有桥接已解析好的旋转接口。
     */
    public static CollisionTailRig collisionTails(Object runtime, Map<String, Object> actual, Method[] set, Method bind) {
        var p = profile(runtime, actual);
        if (p == null || p.layout.groups().isEmpty()) return CollisionTailRig.EMPTY;
        try {
            var lookup = MethodHandles.publicLookup();
            var writer = MethodType.methodType(void.class, Object.class, float.class);
            MethodHandle[] out = {lookup.unreflect(set[0]).asType(writer), lookup.unreflect(set[1]).asType(writer),
                    lookup.unreflect(set[2]).asType(writer)};
            var hiddenChildren = lookup.unreflect(childrenHidden).asType(MethodType.methodType(boolean.class, Object.class));
            Map<String, CollisionTailRig.Node> nodes = new HashMap<>();
            for (var b : p.bones.values()) {
                Object raw = actual.get(b.name);
                var loc = (ILocationBone) locate.invoke(raw);
                Vector3f center = null;
                if (!b.corners.isEmpty()) {
                    center = new Vector3f();
                    for (var v : b.corners) center.add(v);
                    center.div(b.corners.size());
                }
                nodes.put(b.name, new CollisionTailRig.Node(b.name, b.parent, b.pivot,
                        new Vector3f((Vector3f) bind.invoke(raw)), center) {
                    protected void read(Vector3f v) {
                        v.set(loc.getRotationX(), loc.getRotationY(), loc.getRotationZ());
                    }

                    protected void write(float x, float y, float z) {
                        try {
                            out[0].invokeExact(raw, x);
                            out[1].invokeExact(raw, y);
                            out[2].invokeExact(raw, z);
                        } catch (Throwable error) {
                            throw new IllegalStateException(error);
                        }
                    }

                    protected boolean visible() {
                        try {
                            return !(boolean) hiddenChildren.invokeExact(raw) && Math.abs(loc.getScaleX() * loc.getScaleY() * loc.getScaleZ()) > 1e-7f;
                        } catch (Throwable error) {
                            throw new IllegalStateException(error);
                        }
                    }
                });
            }
            return CollisionTailRig.build(p.layout, nodes, false);
        } catch (ReflectiveOperationException | LinkageError ex) {
            org.apache.logging.log4j.LogManager.getLogger().debug("该模型未能绑定碰撞尾链", ex);
            return CollisionTailRig.EMPTY;
        }
    }

    /**
     * 只在首次玩尾巴且发生碰撞时查询；包括尾链本身以及会间接移动抓点的所有父骨。
     */
    static Set<String> collisionTailParents(Object runtime, Map<String, Object> actual) {
        Profile profile = profile(runtime, actual);
        if (profile == null) return Set.of();
        Set<String> ancestors = new HashSet<>();
        for (String tip : profile.layout.bindings().keySet()) {
            for (Bone b = profile.bones.get(tip); b != null && ancestors.add(b.name); b = profile.bones.get(b.parent)) {
            }
        }
        return ancestors;
    }

    private static int tailCount(Set<String> names) {
        int count = 0;
        for (String key : names) if (TailGroups.numbered(key, "Tail")) count++;
        return count;
    }

    private static Profile profile(Object runtime, Map<String, Object> actual) {
        if (failed) return null;
        try {
            initialize();
            load();
            int stamp = 0;
            int actualTails = 0;
            for (var entry : actual.entrySet()) {
                stamp += entry.getKey().hashCode() ^ System.identityHashCode(entry.getValue());
                if (TailGroups.numbered(entry.getKey(), "Tail")) actualTails++;
            }
            Cached cached = CACHE.get(runtime);
            if (cached != null && cached.identity == stamp) return cached.profile.orElse(null);
            Profile best = null;
            int count = -1;
            for (var p : profiles) {
                if (actualTails != p.tailCount || p.bones.size() <= count || p.bones.size() > actual.size()) continue;
                boolean matches = true;
                for (var b : p.bones.values()) {
                    Object raw = actual.get(b.name);
                    if (raw == null) {
                        matches = false;
                        break;
                    }
                    ILocationBone loc = (ILocationBone) locate.invoke(raw);
                    if (b.pivot.distance(loc.getPivotX(), loc.getPivotY(), loc.getPivotZ()) > .08f) {
                        matches = false;
                        break;
                    }
                }
                if (matches) {
                    best = p;
                    count = p.bones.size();
                }
            }
            CACHE.put(runtime, new Cached(stamp, Optional.ofNullable(best)));
            return best;
        } catch (Exception | LinkageError ex) {
            fail(ex);
            return null;
        }
    }

    public static void capture(Object animatable, Object texture, PoseStack rendered) {
        if (failed) return;
        try {
            initialize();
            Object e = entity.invoke(animatable);
            if (!(e instanceof EntityMaid maid) || !TailInteractionState.wantsAnchors(maid.getId())) return;
            Object runtime = model.invoke(animatable);
            if (runtime == null) return;
            var actual = YsmSkeleton.get(runtime, maid.getYsmModelId()).named;
            var identity = new TailHitProjection.ModelKey(runtime, texture);
            Profile p = profile(runtime, actual);
            if (p == null) {
                TailHitProjection.capture(maid.getId(), identity, EMPTY, Map.of());
                return;
            }
            Map<String, List<Vector3f>> parts = new HashMap<>();
            Map<String, Matrix4f> parents = new HashMap<>();
            for (var b : p.bones.values()) {
                if (b.corners.isEmpty() && !p.layout.bindings().containsKey(b.name)) continue;
                LinkedList<Bone> chain = new LinkedList<>();
                Bone current = b;
                Set<String> seen = new HashSet<>();
                while (current != null && seen.add(current.name)) {
                    chain.addFirst(current);
                    current = p.bones.get(current.parent);
                }
                PoseStack stack = new PoseStack();
                stack.last().pose().set(rendered.last().pose());
                boolean visible = true;
                for (var ancestor : chain) {
                    Object raw = actual.get(ancestor.name);
                    ILocationBone loc = (ILocationBone) locate.invoke(raw);
                    if (Math.abs(loc.getScaleX() * loc.getScaleY() * loc.getScaleZ()) < 1e-8f
                            || ancestor != b && (Boolean) childrenHidden.invoke(raw)
                            || ancestor == b && (Boolean) hidden.invoke(raw)) {
                        visible = false;
                        break;
                    }
                    if (ancestor == b) parents.put(b.name, new Matrix4f(stack.last().pose()));
                    RenderUtils.prepMatrixForBone(stack, loc);
                }
                if (visible) {
                    Matrix4f matrix = stack.last().pose();
                    List<Vector3f> points = new ArrayList<>();
                    for (var corner : b.corners) points.add(matrix.transformPosition(new Vector3f(corner).div(16)));
                    parts.put(b.name, points);
                }
            }
            TailHitProjection.capture(maid.getId(), identity, p.layout, parts, parents);
        } catch (Exception | LinkageError ex) {
            fail(ex);
        }
    }

    private static void fail(Throwable ex) {
        failed = true;
        CACHE.clear();
        TailHitProjection.clear();
        org.apache.logging.log4j.LogManager.getLogger().warn("Tail anchor adapter unavailable; YSM animation bridge is unchanged", ex);
    }
}
