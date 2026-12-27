package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.client.*;
import com.github.JumDa5he.moreanimation.client.render.BoneGeometry;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.groom.GroomingRig.Part;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.*;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.*;

import java.util.*;

/**
 * 两种后端共用的表面几何与有界旋转，矩阵全部保存副本。
 */
public final class GroomingGeometry {
    public interface Bone {
        String name();

        String parent();

        ILocationBone pose();

        List<Vector3f[]> cubes();

        default boolean hasGeometry() {
            return !cubes().isEmpty();
        }

        boolean visible();

        boolean childrenVisible();

        void rotation(Vector3f value);

        float[] snapshot();

        void apply(float[] values);

        Vector3f bind();
    }

    private record Saved(Bone bone, float[] value) {
    }

    private static final class Frozen {
        final UUID session;
        final Object model;
        final GroomingRig rig;
        long since = -1;
        final Map<String, float[]> pose = new HashMap<>();
        final Map<String, Quaternionf> ears = new HashMap<>();
        final Map<String, int[]> collisionParts = new HashMap<>();

        Frozen(UUID session, Object model, GroomingRig rig) {
            this.session = session;
            this.model = model;
            this.rig = rig;
        }
    }

    private static final Map<UUID, Frozen> FROZEN = new HashMap<>();

    public static void forget(UUID id) {
        FROZEN.remove(id);
    }

    public static boolean ready(UUID id) {
        var f = FROZEN.get(id);
        return f != null && !f.pose.isEmpty();
    }

    /**
     * 这里的索引直接来自本次梳毛使用的模型清单，旁观者沿用已经同步的刷动与固定状态。
     */
    public static boolean ownsTailForCollision(UUID id, String group) {
        var f = FROZEN.get(id);
        var parts = f == null ? null : f.collisionParts.get(group);
        return parts != null && parts.length > 0 && GroomingTails.ownsForCollision(id, parts[0]);
    }

    public static int brushedSegment(UUID id, String group) {
        var f = FROZEN.get(id);
        var parts = f == null ? null : f.collisionParts.get(group);
        return parts == null ? -1 : GroomingClient.brushSegment(id, group, parts);
    }

    private static final Map<Object, List<Saved>> SAVED = new IdentityHashMap<>();
    private static final Map<Object, Runnable> FINAL_SURFACES = new IdentityHashMap<>();
    private static boolean restoreReported;

    public static void restore(Object key) {
        FINAL_SURFACES.remove(key);
        var saved = SAVED.remove(key);
        if (saved == null) return;
        for (int i = saved.size() - 1; i >= 0; i--) {
            var item = saved.get(i);
            try {
                item.bone.apply(item.value);
            } catch (RuntimeException | LinkageError error) {
                if (!restoreReported) org.apache.logging.log4j.LogManager.getLogger().warn(
                        "梳毛姿态还原失败，继续恢复其他骨骼 {}", item.bone.name(), error);
                restoreReported = true;
            }
        }
    }

    /**
     * 拾取和渲染共用约束后的骨姿态，每遍主体绘制至多采一次，取消绘制则随还原丢弃。
     */
    public static void captureFinal(Object key) {
        var pending = FINAL_SURFACES.remove(key);
        if (pending != null) pending.run();
    }

    public static void clear() {
        for (var key : new ArrayList<>(SAVED.keySet())) restore(key);
        FINAL_SURFACES.clear();
        FROZEN.clear();
        restoreReported = false;
    }

    public static void gecko(EntityMaid m, AnimatedGeoModel model, PoseStack stack) {
        if (!GroomingSession.controls(m) || model == null || m.isYsmModel()) return;
        restore(model);
        Map<String, Bone> bones = new TreeMap<>();
        for (var b : model.bones().values())
            bones.put(b.getName(), new Bone() {
                // 包装对象每次应用重建，只复用本次只读局部几何；显隐和最终姿态仍实时读取。
                private List<Vector3f[]> localCubes;

                public String name() {
                    return b.getName();
                }

                public String parent() {
                    return b.geoBone().parent() == null ? "" : b.geoBone().parent().name();
                }

                public ILocationBone pose() {
                    return b;
                }

                public boolean visible() {
                    return !b.isHidden() && !b.cubesAreHidden();
                }

                public boolean childrenVisible() {
                    return !b.childBonesAreHiddenToo();
                }

                public void rotation(Vector3f v) {
                    b.setRotationX(v.x);
                    b.setRotationY(v.y);
                    b.setRotationZ(v.z);
                }

                public Vector3f bind() {
                    var v = b.getInitialSnapshot();
                    return new Vector3f(v.rotationValueX, v.rotationValueY, v.rotationValueZ);
                }

                public float[] snapshot() {
                    return new float[]{b.getRotationX(), b.getRotationY(), b.getRotationZ(), b.getPositionX(), b.getPositionY(), b.getPositionZ(), b.getScaleX(), b.getScaleY(), b.getScaleZ()};
                }

                public void apply(float[] v) {
                    rotation(new Vector3f(v[0], v[1], v[2]));
                    b.setPositionX(v[3]);
                    b.setPositionY(v[4]);
                    b.setPositionZ(v[5]);
                    b.setScaleX(v[6]);
                    b.setScaleY(v[7]);
                    b.setScaleZ(v[8]);
                }

                public boolean hasGeometry() {
                    return b.geoBone().cubes().getCubeCount() > 0;
                }

                public List<Vector3f[]> cubes() {
                    if (localCubes != null) return localCubes;
                    var mesh = b.geoBone().cubes();
                    List<Vector3f[]> result = new ArrayList<>();
                    for (int i = 0; i < mesh.getCubeCount(); i++) result.add(BoneGeometry.corners(mesh, i));
                    return localCubes = result;
                }
            });
        apply(m, model, bones, stack);
    }

    private static boolean shown(Bone b, Map<String, Bone> bones) {
        if (!b.visible()) return false;
        Set<String> seen = new HashSet<>();
        while (b != null && seen.add(b.name())) {
            var p = b.pose();
            if (java.lang.Math.abs(p.getScaleX() * p.getScaleY() * p.getScaleZ()) < 1e-6f) return false;
            b = bones.get(b.parent());
            if (b != null && !b.childrenVisible()) return false;
        }
        return true;
    }

    public static Matrix4f matrix(Bone b, Map<String, Bone> bones, Matrix4f root, boolean include) {
        var chain = new ArrayDeque<Bone>();
        Set<String> seen = new HashSet<>();
        if (!include) b = bones.get(b.parent());
        while (b != null && seen.add(b.name())) {
            chain.addFirst(b);
            b = bones.get(b.parent());
        }
        var result = new Matrix4f(root);
        for (var ancestor : chain) BoneGeometry.append(result, ancestor.pose());
        return result;
    }

    private static boolean under(Bone bone, Bone ancestor, Map<String, Bone> bones) {
        Set<String> seen = new HashSet<>();
        while (bone != null && seen.add(bone.name())) {
            if (bone == ancestor) return true;
            bone = bones.get(bone.parent());
        }
        return false;
    }

    public static void apply(EntityMaid m, Object key, Map<String, Bone> bones, PoseStack root) {
        boolean mainView = EffectRenderContext.mainEntity(m);
        if (!mainView && !EffectRenderContext.shadowPass()) return;
        var session = GroomingSession.CLIENT.get(m.getUUID());
        if (session == null) return;
        var frozen = FROZEN.get(m.getUUID());
        if (frozen == null || !frozen.session.equals(session.session()) || frozen.model != key
                || !frozen.rig.matches(bones)) {
            frozen = new Frozen(session.session(), key, new GroomingRig(bones));
            FROZEN.put(m.getUUID(), frozen);
        }
        var rig = frozen.rig;
        Bone head = rig.head == null ? null : bones.get(rig.head);
        Bone upper = rig.upper == null ? null : bones.get(rig.upper);
        if (upper == null || head == null || !shown(head, bones)) {
            if (mainView) GroomingClient.unsupported(m);
            return;
        }
        if (mainView) GroomingClient.valid(m, key);
        if (!GroomingSession.posed(m)) return;
        long now = m.level().getGameTime();
        if (frozen.since < 0) frozen.since = now;
        if (frozen.pose.isEmpty() && now - frozen.since >= 10)
            for (var b : bones.values()) frozen.pose.put(b.name(), b.snapshot());
        List<Saved> saved = new ArrayList<>();
        SAVED.put(key, saved);
        for (var b : bones.values()) {
            saved.add(new Saved(b, b.snapshot()));
            var pose = frozen.pose.get(b.name());
            if (pose != null) b.apply(pose);
        }

        // 人形梳毛只临时隐藏独立狐狸分支；必须在冻结姿态之后、表面采样之前处理。
        // 原缩放已由 SAVED 记录，绘制结束恢复；不修改动画资源或普通形态选择。
        if (!m.isYsmModel()) {
            Bone fox = rig.fox == null ? null : bones.get(rig.fox);
            if (fox != null && !under(head, fox, bones) && !under(upper, fox, bones)) {
                float[] pose = fox.snapshot();
                pose[6] = pose[7] = pose[8] = 0;
                fox.apply(pose);
            }
        }

        Vector3f point = new Vector3f(upper.pose().getPivotX(), upper.pose().getPivotY() + 1, upper.pose().getPivotZ()).div(16);
        point = matrix(upper, bones, new Matrix4f(), true).transformPosition(point);
        float scale = new Vector3f(root.last().pose().m00(), root.last().pose().m01(), root.last().pose().m02()).length();
        // 只补原睡姿依赖的一次躺倒变换；不修改动画文件或实体的真正睡眠状态。
        root.translate(0, GroomingSession.HEIGHT * .45 / java.lang.Math.max(.1, scale), 0);
        root.mulPose(new Quaternionf().rotationX((float) (java.lang.Math.PI / 2)));
        root.translate(-point.x, -point.y, -point.z);
        var own = GroomingClient.own();
        boolean local = mainView && own != null && own.maid().equals(m.getUUID());
        var groups = rig.tails.groups();
        var bindings = rig.tails.bindings();
        var parts = rig.parts;
        var indices = rig.indices;
        var beforeTail = new GroomingTransforms(bones, root.last().pose());
        Map<String, GroomingTails.Frame> tailFrames = new HashMap<>();
        Map<String, Vector3f> tailRotations = new HashMap<>();
        for (var group : groups) {
            Bone tailRoot = bones.get(group.id());
            if (tailRoot == null) continue;
            Matrix4f parent = beforeTail.parent(tailRoot);
            var pivot = tailRoot.pose();
            var rootPoint = MaidSurfaceRenderSpace.world(beforeTail.at(tailRoot)
                    .transformPosition(new Vector3f(pivot.getPivotX(), pivot.getPivotY(), pivot.getPivotZ()).div(16)));
            var zero = MaidSurfaceRenderSpace.world(parent.transformPosition(new Vector3f()));
            var xx = MaidSurfaceRenderSpace.world(parent.transformPosition(new Vector3f(1, 0, 0))).subtract(zero);
            var yy = MaidSurfaceRenderSpace.world(parent.transformPosition(new Vector3f(0, 1, 0))).subtract(zero);
            var zz = MaidSurfaceRenderSpace.world(parent.transformPosition(new Vector3f(0, 0, 1))).subtract(zero);
            Matrix3f worldBasis = new Matrix3f((float) xx.x, (float) xx.y, (float) xx.z, (float) yy.x, (float) yy.y, (float) yy.z, (float) zz.x, (float) zz.y, (float) zz.z);
            if (java.lang.Math.abs(worldBasis.determinant()) < 1e-8) continue;
            int tailIndex = indices.getOrDefault(group.id(), -1);
            if (!frozen.collisionParts.containsKey(group.id())) {
                int[] members = new int[group.chain().size()];
                for (int i = 0; i < members.length; i++) members[i] = indices.getOrDefault(group.chain().get(i), -1);
                frozen.collisionParts.put(group.id(), members);
            }
            if (local)
                tailFrames.put("tail/" + group.id(), new GroomingTails.Frame(tailIndex, worldBasis.invert(), rootPoint,
                        flow(tailRoot, bindings.get(group.id()), rig, bones, beforeTail)));
            float[] sampledTail = GroomingTails.sample(m.getUUID(), tailIndex);
            for (String name : group.chain()) {
                Bone joint = bones.get(name);
                var binding = bindings.get(name);
                Vector3f rotation = GroomingTails.rotation(sampledTail, binding.segment());
                float angle = rotation.length();
                // 根部参考轴转换到各节父空间，先计算再应用，不把上一帧或本帧已变形结果当基础。
                if (angle > 1e-6)
                    new Matrix4f(beforeTail.parent(joint)).invert().mul(parent).transformDirection(rotation).normalize(angle);
                tailRotations.put(name, rotation);
            }
        }
        for (var entry : tailRotations.entrySet()) {
            var b = bones.get(entry.getKey());
            var r = entry.getValue();
            float angle = r.length();
            if (angle < 1e-6) continue;
            var p = b.pose();
            var base = new Quaternionf().rotationZYX(p.getRotationZ(), p.getRotationY(), p.getRotationX());
            b.rotation(angles(new Quaternionf().rotationAxis(angle, new Vector3f(r).div(angle)).mul(base)));
        }
        if (local) GroomingTails.frames(tailFrames);
        // 仅操作者需要刷毛射线。方向参考取自固定尾巴之后、局部刷毛之前的姿态。
        if (local) {
            var fixed = new GroomingTransforms(bones, root.last().pose());
            Map<String, Matrix4f> referenceMatrices = new HashMap<>();
            for (var bone : bones.values()) {
                var part = parts.get(bone.name());
                if (part != null && part.binding() != null) {
                    referenceMatrices.put(bone.name(), worldMatrix(fixed.at(bone), m.position()));
                }
            }
            Map<String, GroomingTailPath> paths = new HashMap<>();
            for (var group : groups) {
                var path = tailPath(group, bones, rig, referenceMatrices, m.position());
                if (path != null) paths.put(group.id(), path);
            }
            FINAL_SURFACES.put(key, () -> captureSurfaces(m, key, bones, root, rig, paths, referenceMatrices));
        }
        Set<String> applied = new HashSet<>();
        // 压耳目标来自未受刷动影响的基准姿态，不能用上一帧已压下的耳朵重新求轴。
        if (!frozen.pose.isEmpty()) for (var part : parts.values())
            if (part.id().startsWith("ear/") && !frozen.ears.containsKey(part.driver()))
                frozen.ears.put(part.driver(), earTarget(part, head, parts, bones));
        // 所有局部修正先完成，再统一采样；避免父骨骼晚更新、子骨骼表面早采样造成错位。
        for (var part : parts.values()) {
            var b = bones.get(part.driver());
            if (!applied.add(b.name()) || !part.movable() || frozen.pose.isEmpty()) continue;
            int index = indices.getOrDefault(b.name(), -1);
            Vector3f reaction = GroomingClient.reaction(m.getUUID(), index);
            if (part.binding() != null) {
                var group = rig.chain(part.binding().tailId());
                if (group != null) for (String neighbor : group.chain()) {
                    var nb = bindings.get(neighbor);
                    if (java.lang.Math.abs(nb.segment() - part.binding().segment()) == 1)
                        reaction.add(GroomingClient.reaction(m.getUUID(), indices.getOrDefault(neighbor, -1)).mul(.22f));
                }
            }
            var pose = b.pose();
            Quaternionf base = new Quaternionf().rotationZYX(pose.getRotationZ(), pose.getRotationY(), pose.getRotationX());
            if (part.id().startsWith("ear/")) {
                var target = frozen.ears.get(b.name());
                float weight = java.lang.Math.max(0, java.lang.Math.min(1, reaction.x));
                if (target != null && weight > 0) b.rotation(angles(base.slerp(target, weight)));
            } else {
                float maximum = b == head ? .055f : .52f;
                if (reaction.length() > maximum) reaction.normalize(maximum);
                if (reaction.lengthSquared() > 1e-8)
                    b.rotation(angles(new Quaternionf().rotationXYZ(reaction.x, reaction.y, reaction.z).mul(base)));
            }
        }
    }

    private static void captureSurfaces(EntityMaid m, Object key, Map<String, Bone> bones, PoseStack root,
                                        GroomingRig rig,
                                        Map<String, GroomingTailPath> paths, Map<String, Matrix4f> referenceMatrices) {
        var indices = rig.indices;
        var parts = rig.parts;
        var finalPose = new GroomingTransforms(bones, root.last().pose());
        List<GroomingClient.Surface> surfaces = new ArrayList<>();
        for (var b : bones.values()) {
            if (!b.hasGeometry() || !shown(b, bones) || rig.glow(b.name())) continue;
            Part part = parts.get(b.name());
            Bone driver = part == null ? b : bones.get(part.driver());
            Matrix4f transform = finalPose.at(b), parent = finalPose.parent(driver);
            var direction = flow(driver, part == null ? null : part.binding(), rig, bones, finalPose);
            Vector3f press = new Vector3f(1, 0, 0);
            GroomingClient.Reference reference = null;
            int tailIndex = part != null && part.binding() != null ? indices.getOrDefault(part.binding().tailId(), -1) : -1;
            var path = part != null && part.binding() != null ? paths.get(part.binding().tailId()) : null;
            if (path != null) {
                Matrix4f finalWorld = worldMatrix(transform, m.position());
                if (java.lang.Math.abs(finalWorld.determinant()) > 1e-8) {
                    reference = new GroomingClient.Reference(path, new Matrix4f(referenceMatrices.get(b.name()))
                            .mul(finalWorld.invert()), m.position());
                }
            }
            for (Vector3f[] cube : b.cubes()) {
                net.minecraft.world.phys.Vec3[] corners = new net.minecraft.world.phys.Vec3[8];
                for (int k = 0; k < 8; k++)
                    corners[k] = MaidSurfaceRenderSpace.world(transform.transformPosition(new Vector3f(cube[k])));
                surfaces.add(new GroomingClient.Surface(indices.getOrDefault(driver.name(), -1), part == null ? "" : part.id(), b.name(), corners, parent, part != null && part.movable(), direction, new Vector3f(press), tailIndex, reference, cube));
            }
        }
        GroomingClient.capture(m, key, surfaces);
    }

    private static Matrix4f worldMatrix(Matrix4f rendered, net.minecraft.world.phys.Vec3 origin) {
        var zero = MaidSurfaceRenderSpace.world(rendered.transformPosition(new Vector3f()));
        var x = MaidSurfaceRenderSpace.world(rendered.transformPosition(new Vector3f(1, 0, 0))).subtract(zero);
        var y = MaidSurfaceRenderSpace.world(rendered.transformPosition(new Vector3f(0, 1, 0))).subtract(zero);
        var z = MaidSurfaceRenderSpace.world(rendered.transformPosition(new Vector3f(0, 0, 1))).subtract(zero);
        var t = zero.subtract(origin);
        return new Matrix4f((float) x.x, (float) x.y, (float) x.z, 0, (float) y.x, (float) y.y, (float) y.z, 0, (float) z.x, (float) z.y, (float) z.z, 0, (float) t.x, (float) t.y, (float) t.z, 1);
    }

    private static net.minecraft.world.phys.Vec3 point(Matrix4f transform, Vector3f p, net.minecraft.world.phys.Vec3 origin) {
        var v = transform.transformPosition(new Vector3f(p));
        return origin.add(v.x, v.y, v.z);
    }

    private static GroomingTailPath tailPath(TailGroups.Group group, Map<String, Bone> bones, GroomingRig rig, Map<String, Matrix4f> base, net.minecraft.world.phys.Vec3 origin) {
        var parts = rig.parts;
        List<net.minecraft.world.phys.Vec3> chain = new ArrayList<>();
        Bone last = null;
        for (String name : group.chain()) {
            var b = bones.get(name);
            if (b == null || !shown(b, bones)) return null;
            if (last != null && !b.parent().equals(last.name())) return null;
            var pose = b.pose();
            chain.add(point(base.get(name), new Vector3f(pose.getPivotX(), pose.getPivotY(), pose.getPivotZ()).div(16), origin));
            last = b;
        }
        if (last == null) return null;
        List<net.minecraft.world.phys.Vec3> vertices = new ArrayList<>();
        List<Vector3f> local = new ArrayList<>();
        Matrix4f inverse = new Matrix4f(base.get(last.name())).invert();
        for (var b : bones.values()) {
            var part = parts.get(b.name());
            if (part == null || part.binding() == null || !part.binding().tailId().equals(group.id()) || !part.driver().equals(last.name()) || !shown(b, bones) || rig.glow(b.name()))
                continue;
            for (var cube : b.cubes())
                for (var v : cube) {
                    vertices.add(point(base.get(b.name()), v, origin));
                    local.add(new Matrix4f(inverse).mul(base.get(b.name())).transformPosition(new Vector3f(v)));
                }
        }
        if (vertices.isEmpty()) return null;
        var distinct = new GroomingTailPath(chain);
        var end = chain.get(chain.size() - 1);
        net.minecraft.world.phys.Vec3 direction;
        if (distinct.points.size() > 1)
            direction = end.subtract(distinct.points.get(distinct.points.size() - 2)).normalize();
        else {
            // 单骨尾巴仅接受明显长轴、根部靠近端面的可见几何，圆团或居中枢轴不猜方向。
            Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
            for (var v : local) {
                min.min(v);
                max.max(v);
            }
            Vector3f size = new Vector3f(max).sub(min);
            int axis = size.x >= size.y && size.x >= size.z ? 0 : size.y >= size.z ? 1 : 2;
            float major = size.get(axis), other = java.lang.Math.max(size.get((axis + 1) % 3), size.get((axis + 2) % 3));
            var pose = last.pose();
            Vector3f pivot = new Vector3f(pose.getPivotX(), pose.getPivotY(), pose.getPivotZ()).div(16);
            double fraction = (pivot.get(axis) - min.get(axis)) / major;
            if (major < .025 || major < other * 1.5 || !Double.isFinite(fraction) || (fraction > .3 && fraction < .7))
                return null;
            Vector3f axisVector = new Vector3f().setComponent(axis, fraction <= .3 ? 1 : -1);
            var v = base.get(last.name()).transformDirection(axisVector);
            direction = new net.minecraft.world.phys.Vec3(v.x, v.y, v.z).normalize();
        }
        double far = 0;
        for (var v : vertices) far = java.lang.Math.max(far, v.subtract(end).dot(direction));
        if (far < .015) return null;
        var sum = net.minecraft.world.phys.Vec3.ZERO;
        int count = 0;
        for (var v : vertices)
            if (v.subtract(end).dot(direction) >= far - .01) {
                sum = sum.add(v);
                count++;
            }
        if (count == 0) return null;
        chain.add(sum.scale(1.0 / count));
        return new GroomingTailPath(chain);
    }

    private static Vector3f angles(Quaternionf value) {
        // 当前运行库的 ZYX 提取在 X 分母中用了错误符号；大初始转角会翻面，按旋转矩阵关系还原。
        Quaternionf q = new Quaternionf(value).normalize();
        double sine = java.lang.Math.max(-1, java.lang.Math.min(1, 2 * (q.w * q.y - q.z * q.x)));
        if (java.lang.Math.abs(sine) > .999999) {
            var matrix = new Matrix3f().set(q);
            return new Vector3f(0, (float) java.lang.Math.copySign(java.lang.Math.PI / 2, sine), (float) java.lang.Math.atan2(-matrix.m10(), matrix.m11()));
        }
        return new Vector3f((float) java.lang.Math.atan2(2 * (q.w * q.x + q.y * q.z), 1 - 2 * (q.x * q.x + q.y * q.y)),
                (float) java.lang.Math.asin(sine), (float) java.lang.Math.atan2(2 * (q.w * q.z + q.x * q.y), 1 - 2 * (q.y * q.y + q.z * q.z)));
    }

    private static Quaternionf earTarget(Part part, Bone head, Map<String, Part> parts, Map<String, Bone> bones) {
        Bone b = bones.get(part.driver());
        Vector3f bind = b.bind();
        String name = GroomingRig.normal(b.name());
        // 酒狐左右耳采用本次 Blockbench 压平姿态；镜像只改变局部 Y/Z，耳根不位移。
        float rad = (float) (java.lang.Math.PI / 180);
        boolean left = name.equals("leftear"), right = name.equals("rightear");
        if ((left || right) && java.lang.Math.abs(bind.x + 175.69557f * rad) < .15f && java.lang.Math.abs(java.lang.Math.abs(bind.z) - 115.5836f * rad) < .15f) {
            Vector3f target = new Vector3f(bind).add(40.6386f * rad, (left ? 1 : -1) * 28.2035f * rad, (left ? 1 : -1) * 30.4078f * rad);
            return new Quaternionf().rotationZYX(target.z, target.y, target.x);
        }
        var pose = b.pose();
        Quaternionf base = new Quaternionf().rotationZYX(pose.getRotationZ(), pose.getRotationY(), pose.getRotationX());
        Matrix4f parent = matrix(b, bones, new Matrix4f(), false), inverse = new Matrix4f(parent).invert();
        Vector3f root = matrix(b, bones, new Matrix4f(), true).transformPosition(new Vector3f(pose.getPivotX(), pose.getPivotY(), pose.getPivotZ()).div(16));
        Vector3f tip = new Vector3f(root);
        float far = 0;
        for (var child : bones.values())
            if (parts.containsKey(child.name()) && parts.get(child.name()).id().equals(part.id())) {
                Matrix4f transform = matrix(child, bones, new Matrix4f(), true);
                for (var cube : child.cubes())
                    for (var v : cube) {
                        Vector3f point = transform.transformPosition(new Vector3f(v));
                        float d = point.distanceSquared(root);
                        if (d > far) {
                            tip.set(point);
                            far = d;
                        }
                    }
            }
        if (far < 1e-6) return base;
        Vector3f from = inverse.transformDirection(tip.sub(root)).normalize();
        Vector3f toward = inverse.transformDirection(matrix(head, bones, new Matrix4f(), true).transformDirection(new Vector3f(0, -.35f, -1))).normalize();
        float angle = (float) java.lang.Math.acos(java.lang.Math.max(-1, java.lang.Math.min(1, from.dot(toward))));
        Vector3f axis = from.cross(toward);
        if (axis.lengthSquared() < 1e-7) return base;
        return new Quaternionf().rotationAxis(java.lang.Math.min(angle, 55 * rad), axis.normalize()).mul(base);
    }

    private static net.minecraft.world.phys.Vec3 flow(Bone b, TailGroups.Binding binding, GroomingRig rig,
                                                      Map<String, Bone> bones, GroomingTransforms pose) {
        Bone start = b, end = null;
        if (binding != null) {
            var group = rig.chain(binding.tailId());
            if (group != null) {
                int at = group.chain().indexOf(b.name());
                if (at + 1 < group.chain().size()) end = bones.get(group.chain().get(at + 1));
                else if (at > 0) {
                    start = bones.get(group.chain().get(at - 1));
                    end = b;
                }
            }
        }
        if (end == null) end = b;
        Vector3f a = pose.at(start).transformPosition(new Vector3f(start.pose().getPivotX(), start.pose().getPivotY(), start.pose().getPivotZ()).div(16));
        Vector3f z = pose.at(end).transformPosition(new Vector3f(end.pose().getPivotX(), end.pose().getPivotY() - (binding == null ? 2 : 0), end.pose().getPivotZ()).div(16));
        if (a.distanceSquared(z) < 1e-8) {
            Vector3f pivot = new Vector3f(b.pose().getPivotX(), b.pose().getPivotY(), b.pose().getPivotZ()).div(16), tip = new Vector3f(pivot);
            float far = 0;
            for (var cube : b.cubes())
                for (var corner : cube) {
                    float d = corner.distanceSquared(pivot);
                    if (d > far) {
                        tip.set(corner);
                        far = d;
                    }
                }
            z = pose.at(b).transformPosition(tip);
        }
        return MaidSurfaceRenderSpace.world(z).subtract(MaidSurfaceRenderSpace.world(a)).normalize();
    }
}
