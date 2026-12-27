package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.client.render.BoneGeometry;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockCube;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.*;
import java.util.function.Function;

/**
 * 只读最终可见几何；不切换动画，不改变骨骼，也不以实体碰撞箱代替身体轮廓。
 */
public final class BlanketPoseCapture {
    static final int MAX_PARTS = 2048;
    private static final int MAX_MODEL_CACHES = 128, MAX_CACHED_CUBES = 8192;
    private static final Map<BedrockCube, List<Vector3f>> BEDROCK_CUBES = new WeakHashMap<>();
    private static final Map<Object, List<List<Vector3f>>> GECKO_CUBES = new WeakHashMap<>();
    private static final Map<Object, Map<String, BlanketSupport.Role>> ROLES = new WeakHashMap<>();
    private static final Set<String> WARNED = new HashSet<>();
    private static int geckoCubeCount;

    private BlanketPoseCapture() {
    }

    /**
     * 世界或资源更换时释放本实验的静态几何副本，不触碰模型自身缓存。
     */
    public static void clear() {
        BEDROCK_CUBES.clear();
        GECKO_CUBES.clear();
        ROLES.clear();
        WARNED.clear();
        geckoCubeCount = 0;
    }

    static String normalized(String name) {
        if (name == null) return "";
        String lower = name.toLowerCase(Locale.ROOT);
        StringBuilder result = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') result.append(c);
        }
        return result.toString();
    }

    static String head(Collection<String> names) {
        for (String wanted : List.of("head", "mhead", "bipedhead", "allhead"))
            for (String name : names) if (normalized(name).equals(wanted)) return name;
        return "";
    }

    static BlanketSupport.Role role(String name, String head, Function<String, String> parent) {
        String own = normalized(name);
        if (name.equals(head)) return BlanketSupport.Role.HEAD;
        Set<String> seen = new HashSet<>();
        for (String current = name; current != null && !current.isEmpty() && seen.add(current); current = parent.apply(current)) {
            String n = normalized(current);
            if (n.startsWith("ysmglow") || n.contains("locator") || n.contains("positioning")
                    || n.equals("background") || n.equals("frame")) return BlanketSupport.Role.IGNORE;
            if (n.startsWith("tail") || n.startsWith("bodytail") || n.startsWith("shippo"))
                return BlanketSupport.Role.TAIL;
            if (n.equals("leftarm") || n.equals("rightarm") || n.equals("armleft") || n.equals("armright")
                    || n.equals("bipedleftarm") || n.equals("bipedrightarm")) return BlanketSupport.Role.ARM;
            if (current.equals(head)) {
                if (own.contains("eye") || own.contains("mouth") || own.contains("brow") || own.contains("face"))
                    return BlanketSupport.Role.IGNORE;
                return BlanketSupport.Role.HEAD_DETAIL;
            }
        }
        if (own.contains("eye") || own.contains("mouth") || own.contains("eyebrow")) return BlanketSupport.Role.IGNORE;
        return BlanketSupport.Role.BODY;
    }

    private static Map<String, BlanketSupport.Role> roles(Object key, Collection<String> names, Function<String, String> parent) {
        var cached = ROLES.get(key);
        if (cached != null) return cached;
        String head = head(names);
        Map<String, BlanketSupport.Role> mapped = new HashMap<>();
        for (String name : names) mapped.put(name, role(name, head, parent));
        cached = Map.copyOf(mapped);
        if (ROLES.size() >= MAX_MODEL_CACHES) ROLES.clear();
        ROLES.put(key, cached);
        return cached;
    }

    static void add(List<BlanketSupport.Part> result, String name, BlanketSupport.Role role,
                    Matrix4f transform, List<Vector3f> local) {
        if (role == BlanketSupport.Role.IGNORE || local.size() != 8 || !transform.isFinite()) return;
        if (result.size() >= MAX_PARTS) throw new SampleLimitException();
        List<Vec3> world = new ArrayList<>(8);
        Vector3f transformed = new Vector3f();
        for (Vector3f point : local) {
            Vec3 p = BlanketSupport.worldPoint(transform.transformPosition(transformed.set(point)));
            if (!Double.isFinite(p.x) || !Double.isFinite(p.y) || !Double.isFinite(p.z)) return;
            world.add(p);
        }
        result.add(new BlanketSupport.Part(name, role, world));
    }

    static void failed(String backend, Throwable error) {
        if (WARNED.add(backend)) org.apache.logging.log4j.LogManager.getLogger()
                .warn("被子轮廓采样暂不可用，保留原模型渲染：{}", backend, error);
    }

    public static void gecko(EntityMaid maid, AnimatedGeoModel model, PoseStack rendered, MultiBufferSource buffers) {
        if (model == null || maid.isYsmModel() || !BlanketSupport.accepts(maid, buffers)
                || !BlanketSupport.wantsCapture(maid, model, maid.getModelId())) return;
        List<BlanketSupport.Part> result = new ArrayList<>();
        try {
            Function<String, String> parent = name -> {
                var b = model.bones().get(name);
                return b == null || b.geoBone().parent() == null ? "" : b.geoBone().parent().name();
            };
            var roles = roles(model.geoModel(), model.bones().keySet(), parent);
            PoseStack stack = new PoseStack();
            stack.last().pose().set(rendered.last().pose());
            Set<AnimatedGeoBone> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            boolean hood = BlanketSupport.needsHeadDetails(maid);
            for (var root : model.topLevelBones()) geckoBone(root, stack, roles, result, visited, hood, 0);
        } catch (RuntimeException | LinkageError error) {
            if (!(error instanceof SampleLimitException)) failed("tlm-gecko", error);
            BlanketSupport.captureFailure(maid, model, "tlm-gecko", maid.getModelId(),
                    error instanceof SampleLimitException ? "可见支撑超过2048个，未使用截断采样" : "最终几何读取失败");
            return;
        }
        BlanketSupport.capture(maid, model, "tlm-gecko", maid.getModelId(), List.copyOf(result));
    }

    private static void geckoBone(AnimatedGeoBone bone, PoseStack stack, Map<String, BlanketSupport.Role> roles,
                                  List<BlanketSupport.Part> result, Set<AnimatedGeoBone> visited, boolean hood, int depth) {
        // 当前 TLM 仍会绘制仅一轴压平的面；两轴归零才停止该分支。
        int visibleAxes = (bone.getScaleX() == 0 ? 0 : 1) + (bone.getScaleY() == 0 ? 0 : 1)
                + (bone.getScaleZ() == 0 ? 0 : 1);
        if (depth > 128 || !visited.add(bone) || visibleAxes < 2) return;
        stack.pushPose();
        RenderUtils.prepMatrixForBone(stack, bone);
        if (!bone.isHidden() && !bone.cubesAreHidden()) {
            var mesh = bone.geoBone().cubes();
            var role = roles.getOrDefault(bone.getName(), BlanketSupport.Role.BODY);
            if (role != BlanketSupport.Role.IGNORE && (hood || role != BlanketSupport.Role.HEAD_DETAIL) && mesh.getCubeCount() > 0) {
                // 局部立方体不随姿态改变，每份模型只建一次；每次仅应用当前最终骨骼矩阵。
                var cubes = GECKO_CUBES.get(mesh);
                if (cubes == null) {
                    cubes = geckoCubes(bone);
                    // 弱键允许卸载模型回收，容量限制避免资源包同时保留大量模型时无限增长。
                    if (geckoCubeCount + cubes.size() > MAX_CACHED_CUBES) {
                        GECKO_CUBES.clear();
                        geckoCubeCount = 0;
                    }
                    GECKO_CUBES.put(mesh, cubes);
                    geckoCubeCount += cubes.size();
                }
                for (var corners : cubes) {
                    add(result, bone.getName(), role, stack.last().pose(), corners);
                }
            }
        }
        if (!bone.childBonesAreHiddenToo()) for (var child : bone.children())
            geckoBone(child, stack, roles, result, visited, hood, depth + 1);
        stack.popPose();
    }

    private static List<List<Vector3f>> geckoCubes(AnimatedGeoBone bone) {
        var mesh = bone.geoBone().cubes();
        if (mesh.getCubeCount() > MAX_PARTS) throw new SampleLimitException();
        List<List<Vector3f>> result = new ArrayList<>(Math.min(MAX_PARTS, mesh.getCubeCount()));
        for (int i = 0; i < mesh.getCubeCount() && i < MAX_PARTS; i++) {
            // 烘焙网格已经使用格单位，骨骼枢轴仍由 RenderUtils 做像素换算。
            result.add(List.of(BoneGeometry.corners(mesh, i)));
        }
        return List.copyOf(result);
    }

    public static void bedrock(EntityMaid maid, BedrockModel<?> model, PoseStack rendered, MultiBufferSource buffers) {
        if (maid.isYsmModel() || !BlanketSupport.accepts(maid, buffers) || !BlanketSupport.wantsCapture(maid, model, maid.getModelId()))
            return;
        List<BlanketSupport.Part> result = new ArrayList<>();
        try {
            var bones = model.getModelMap();
            Map<BedrockPart, String> names = new IdentityHashMap<>();
            bones.forEach((name, part) -> names.put(part, name));
            Function<String, String> parent = name -> {
                BedrockPart part = bones.get(name);
                return part == null ? "" : names.getOrDefault(part.parent, "");
            };
            var roles = roles(model, bones.keySet(), parent);
            PoseStack stack = new PoseStack();
            stack.last().pose().set(rendered.last().pose());
            Set<BedrockPart> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            boolean hood = BlanketSupport.needsHeadDetails(maid);
            for (var bone : bones.values())
                if (bone.parent == null)
                    bedrockBone(bone, stack, names, roles, "", BlanketSupport.Role.BODY, result, seen, hood, 0);
        } catch (RuntimeException | LinkageError error) {
            if (!(error instanceof SampleLimitException)) failed("tlm-bedrock", error);
            BlanketSupport.captureFailure(maid, model, "tlm-bedrock", maid.getModelId(),
                    error instanceof SampleLimitException ? "可见支撑超过2048个，未使用截断采样" : "最终几何读取失败");
            return;
        }
        BlanketSupport.capture(maid, model, "tlm-bedrock", maid.getModelId(), List.copyOf(result));
    }

    private static void bedrockBone(BedrockPart bone, PoseStack stack, Map<BedrockPart, String> names,
                                    Map<String, BlanketSupport.Role> roles, String inheritedName,
                                    BlanketSupport.Role inheritedRole, List<BlanketSupport.Part> result,
                                    Set<BedrockPart> seen, boolean hood, int depth) {
        // Bedrock 原生渲染以两轴接近零判定不可见，保留纸板等单轴薄面。
        int visibleAxes = (Math.abs(bone.xScale) < 1e-5f ? 0 : 1) + (Math.abs(bone.yScale) < 1e-5f ? 0 : 1)
                + (Math.abs(bone.zScale) < 1e-5f ? 0 : 1);
        if (depth > 128 || !seen.add(bone) || !bone.visible || visibleAxes < 2) return;
        String name = names.getOrDefault(bone, inheritedName);
        var role = names.containsKey(bone) ? roles.getOrDefault(name, BlanketSupport.Role.BODY) : inheritedRole;
        stack.pushPose();
        bone.translateAndRotateAndScale(stack);
        if (role != BlanketSupport.Role.IGNORE && (hood || role != BlanketSupport.Role.HEAD_DETAIL)) for (var cube : bone.cubes) {
            // 单个带旋转立方体会生成无名称的子部件，沿真实 children 链一并采样。
            var points = BEDROCK_CUBES.get(cube);
            if (points == null) {
                points = bedrockCube(cube);
                if (BEDROCK_CUBES.size() >= MAX_CACHED_CUBES) BEDROCK_CUBES.clear();
                BEDROCK_CUBES.put(cube, points);
            }
            add(result, name, role, stack.last().pose(), points);
        }
        for (var child : bone.children) bedrockBone(child, stack, names, roles, name, role, result, seen, hood, depth + 1);
        stack.popPose();
    }

    private static List<Vector3f> bedrockCube(BedrockCube cube) {
        // 用模型自己的立方体编译器读取局部顶点，不反射私有尺寸，也不向真实渲染缓冲区写入。
        BoundsConsumer bounds = new BoundsConsumer();
        Vector3f[] normals = new Vector3f[6];
        Arrays.setAll(normals, i -> new Vector3f());
        cube.compile(new PoseStack().last(), normals, bounds, 0, 0, 1, 1, 1, 1);
        if (bounds.count == 0) return List.of();
        List<Vector3f> corners = new ArrayList<>(8);
        for (int k = 0; k < 8; k++)
            corners.add(new Vector3f((k & 1) == 0 ? bounds.min.x : bounds.max.x,
                    (k & 2) == 0 ? bounds.min.y : bounds.max.y, (k & 4) == 0 ? bounds.min.z : bounds.max.z));
        return List.copyOf(corners);
    }

    private static final class BoundsConsumer implements VertexConsumer {
        final Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        int count;

        public VertexConsumer addVertex(float x, float y, float z) {
            Vector3f p = new Vector3f((float) x, (float) y, (float) z);
            min.min(p);
            max.max(p);
            count++;
            return this;
        }

        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }

    private static final class SampleLimitException extends RuntimeException {
    }
}
