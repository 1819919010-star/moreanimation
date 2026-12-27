package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
import com.github.JumDa5he.moreanimation.client.GeckoTailAnchors;
import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.client.TailInteractionState;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmTailAnchors;
import com.github.JumDa5he.moreanimation.groom.GroomingGeometry;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模型只持有不可变的尾链描述与本次绘制的写回记录。物理历史归实体所有。
 */
public final class CollisionTailRig {
    public static final CollisionTailRig EMPTY = new CollisionTailRig(new Group[0], false);
    private final Group[] groups;
    private final CollisionTailDynamics.Chain[] description;
    private final float xSign;
    private final Quaternionf delta = new Quaternionf();
    private final Vector3f lag = new Vector3f(), axis = new Vector3f(), angles = new Vector3f();
    private int frame;
    private boolean changed;

    public abstract static class Node {
        public final String name;
        final String parentName;
        final Vector3f pivot, rest, center;
        final Quaternionf world = new Quaternionf(), local = new Quaternionf(), bindWorld = new Quaternionf();
        final Vector3f original = new Vector3f(), finalRotation = new Vector3f();
        Node parent;
        int frame = -1;
        boolean changed, shown;

        protected Node(String name, String parent, Vector3f pivot, Vector3f rest, Vector3f center) {
            this.name = name;
            this.parentName = parent;
            this.pivot = pivot;
            this.rest = rest;
            this.center = center;
        }

        protected abstract void read(Vector3f rotation);

        protected abstract void write(float x, float y, float z);

        protected abstract boolean visible();

        protected void appendExtra(Quaternionf rotation) {
        }

        protected void beforeExtra(Vector3f localAxis) {
        }

        void prepare(int stamp) {
            if (frame == stamp) return;
            frame = stamp;
            if (parent != null) parent.prepare(stamp);
            read(original);
            shown = (parent == null || parent.shown) && visible() && original.isFinite();
            if (!shown) return;
            local.rotationZYX(original.z, original.y, original.x);
            updateWorld();
        }

        void updateWorld() {
            if (parent == null) world.set(local);
            else parent.world.mul(local, world);
            appendExtra(world);
        }
    }

    private record Link(Node node, int segment, Vector3f tangent) {
    }

    private static final class Group {
        final CollisionTailDynamics.Chain data;
        final List<Link> primary;
        final List<Link> draws = new ArrayList<>();

        Group(CollisionTailDynamics.Chain data, List<Link> primary) {
            this.data = data;
            this.primary = primary;
            draws.addAll(primary);
        }
    }

    private CollisionTailRig(Group[] groups, boolean nativeAxes) {
        this.groups = groups;
        xSign = nativeAxes ? -1 : 1;
        description = new CollisionTailDynamics.Chain[groups.length];
        for (int i = 0; i < groups.length; i++) description[i] = groups[i].data;
    }

    public static CollisionTailRig gecko(AnimatedGeoModel model) {
        var layout = GeckoTailAnchors.layout(model);
        if (layout.groups().isEmpty()) return EMPTY;
        Map<String, Node> nodes = new HashMap<>();
        for (var b : model.bones().values()) {
            var bone = b.geoBone();
            var mesh = bone.cubes();
            Vector3f center = null;
            if (mesh.getCubeCount() > 0) {
                center = new Vector3f();
                for (int i = 0; i < mesh.getCubeCount(); i++) {
                    center.add(mesh.position(i)).fma(.5f, mesh.dx(i)).fma(.5f, mesh.dy(i)).fma(.5f, mesh.dz(i));
                }
                center.mul(16f / mesh.getCubeCount());
            }
            nodes.put(b.getName(), new Node(b.getName(), bone.parent() == null ? "" : bone.parent().name(),
                    new Vector3f(bone.pivot()), new Vector3f(bone.rotation()), center) {
                protected void read(Vector3f v) {
                    v.set(b.getRotationX(), b.getRotationY(), b.getRotationZ());
                }

                protected void write(float x, float y, float z) {
                    b.setRotation(x, y, z);
                }

                protected boolean visible() {
                    return !b.childBonesAreHiddenToo() && Math.abs(b.getScaleX() * b.getScaleY() * b.getScaleZ()) > 1e-7f;
                }
            });
        }
        return build(layout, nodes, false);
    }

    public static CollisionTailRig ysm(Object runtime, Map<String, Object> actual, Method[] set, Method bind) {
        return YsmTailAnchors.collisionTails(runtime, actual, set, bind);
    }

    public static CollisionTailRig bedrock(Map<String, BedrockPart> parts) {
        var names = new IdentityHashMap<BedrockPart, String>();
        parts.forEach((n, b) -> names.put(b, n));
        var source = new ArrayList<TailGroups.Node>();
        parts.forEach((n, b) -> {
            boolean geometry = !b.cubes.isEmpty();
            for (var child : b.children)
                if (!names.containsKey(child) && !child.cubes.isEmpty()) {
                    geometry = true;
                    break;
                }
            source.add(new TailGroups.Node(n, names.getOrDefault(b.parent, ""), geometry));
        });
        var layout = TailGroups.build(source);
        if (layout.groups().isEmpty()) return EMPTY;
        var ends = new java.util.HashSet<String>();
        for (var group : layout.groups()) ends.add(group.chain().get(group.chain().size() - 1));
        var geometry = new NativeTip();
        Map<String, Node> nodes = new HashMap<>();
        parts.forEach((n, b) -> {
            Vector3f pivot = new Vector3f();
            BedrockPart part = b;
            for (int i = 0; i < 128 && part != null; i++, part = part.parent) pivot.add(part.x, part.y, part.z);
            var center = ends.contains(n) ? geometry.center(b, names, pivot) : null;
            nodes.put(n, new Node(n, names.getOrDefault(b.parent, ""), pivot,
                    new Vector3f(b.initRotX, b.initRotY, b.initRotZ), center) {
                protected void read(Vector3f v) {
                    v.set(b.xRot, b.yRot, b.zRot);
                }

                protected void write(float x, float y, float z) {
                    b.xRot = x;
                    b.yRot = y;
                    b.zRot = z;
                }

                protected boolean visible() {
                    return b.visible && Math.abs(b.xScale * b.yScale * b.zScale) > 1e-7f;
                }

                protected void appendExtra(Quaternionf q) {
                    q.mul(b.additionalQuaternion);
                }

                protected void beforeExtra(Vector3f axis) {
                    b.additionalQuaternion.transform(axis);
                }
            });
        });
        return build(layout, nodes, true);
    }

    /**
     * 原生 TLM 会把带旋转的方块拆成无名子部件。只在绑定尾尖时读取它实际编译的局部顶点。
     */
    private static final class NativeTip implements VertexConsumer {
        final PoseStack matrix = new PoseStack();
        final Vector3f[] normals = new Vector3f[6];
        final Vector3f sum = new Vector3f();
        int vertices;

        NativeTip() {
            java.util.Arrays.setAll(normals, i -> new Vector3f());
        }

        Vector3f center(BedrockPart terminal, IdentityHashMap<BedrockPart, String> names, Vector3f pivot) {
            vertices = 0;
            sum.zero();
            for (var cube : terminal.cubes) cube.compile(matrix.last(), normals, this, 0, 0, 1, 1, 1, 1);
            for (var child : terminal.children) {
                if (names.containsKey(child)) continue;
                matrix.pushPose();
                child.translateAndRotateAndScale(matrix);
                for (var cube : child.cubes) cube.compile(matrix.last(), normals, this, 0, 0, 1, 1, 1, 1);
                matrix.popPose();
            }
            return vertices == 0 ? null : new Vector3f(sum).mul(16f / vertices).add(pivot);
        }

        public VertexConsumer addVertex(float x, float y, float z) {
            sum.add((float) x, (float) y, (float) z);
            vertices++;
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

    public static CollisionTailRig build(TailGroups.Layout layout, Map<String, Node> nodes, boolean nativeAxes) {
        for (Node b : nodes.values()) b.parent = nodes.get(b.parentName);
        List<Group> result = new ArrayList<>();
        for (var group : layout.groups()) {
            int count = Math.min(group.chain().size(), CollisionTailDynamics.MAX_LINKS);
            if (count == 0 || result.size() >= CollisionTailDynamics.MAX_CHAINS) continue;
            var links = new ArrayList<Link>();
            Vector3f tip = new Vector3f(), previous = null;
            float length = 0;
            for (int i = 0; i < count; i++) {
                Node b = nodes.get(group.chain().get(i));
                if (b == null || !bindAncestry(b, 0) || !b.pivot.isFinite()) break;
                Node child = i + 1 < count ? nodes.get(group.chain().get(i + 1)) : null;
                Vector3f v = child != null ? new Vector3f(child.pivot).sub(b.pivot) :
                        b.center != null ? new Vector3f(b.center).sub(b.pivot) : null;
                if (v == null || !v.isFinite() || v.lengthSquared() < 1e-5f) {
                    if (previous == null) continue;
                    v = new Vector3f(previous);
                }
                previous = new Vector3f(v);
                length += v.length();
                tip.add(b.bindWorld.transform(new Vector3f(v)));
                links.add(new Link(b, links.size(), v.normalize()));
            }
            if (links.isEmpty() || !tip.isFinite() || length < .01f) continue;
            var chain = new CollisionTailDynamics.Chain(group.id(), links.size(), length,
                    (nativeAxes ? -tip.x : tip.x) / length, -tip.z / length);
            var draw = new Group(chain, links);
            for (var entry : layout.bindings().entrySet()) {
                var alias = entry.getValue();
                if (!alias.tailId().equals(group.id()) || group.chain().contains(entry.getKey())) continue;
                Node b = nodes.get(entry.getKey());
                int i = alias.segment();
                if (b != null && i < links.size() && bindAncestry(b, 0))
                    draw.draws.add(new Link(b, i, links.get(i).tangent));
            }
            // 发光外层与本体同一顺序从根到尖写入，共用同一条物理链。
            draw.draws.sort(java.util.Comparator.comparingInt(Link::segment));
            result.add(draw);
        }
        return result.isEmpty() ? EMPTY : new CollisionTailRig(result.toArray(Group[]::new), nativeAxes);
    }

    private static boolean bindAncestry(Node b, int depth) {
        if (depth > 96 || "FOX".equalsIgnoreCase(b.name) || !b.rest.isFinite()) return false;
        b.bindWorld.rotationZYX(b.rest.z, b.rest.y, b.rest.x);
        if (b.parent != null) {
            if (!bindAncestry(b.parent, depth + 1)) return false;
            b.parent.bindWorld.mul(b.bindWorld, b.bindWorld);
        }
        return true;
    }

    public void apply(EntityMaid maid, CollisionTailDynamics state, float partial) {
        apply(maid, state, partial, null, null);
    }

    void apply(EntityMaid maid, CollisionTailDynamics state, float partial, PoseContactRig contacts, BedImpactPose bed) {
        if (changed) restore();
        if (state == null || groups.length == 0) return;
        state.bind(description);
        applyPose(maid, state, Math.min(1, Math.max(0, partial)), contacts, bed);
    }

    void applyPose(EntityMaid maid, CollisionTailDynamics state, float partial) {
        applyPose(maid, state, partial, null, null);
    }

    private void applyPose(EntityMaid maid, CollisionTailDynamics state, float partial, PoseContactRig contacts, BedImpactPose bed) {
        float weight = maid == null ? 1 : CollisionModelOverlay.postureWeight(maid);
        ++frame;
        for (int g = 0; g < groups.length; g++) {
            Group group = groups[g];
            int through = maid == null ? -1 : GroomingGeometry.brushedSegment(maid.getUUID(), group.data.id());
            int touching = contacts == null ? -1 : contacts.selfSegment(group.data.id());
            state.protect(g, through);
            if (maid != null && held(maid, group.data.id())) {
                state.suspend(g);
                continue;
            }
            if (through >= group.primary.size() - 1) continue;
            List<Link> draws = group.draws;
            for (int i = 0; i < draws.size(); i++) {
                Link link = draws.get(i);
                if (link.segment <= through) continue;
                float localWeight = link.segment == touching ? .55f * weight : weight;
                float x = localWeight * state.value(g, link.segment, true, partial), z = localWeight * state.value(g, link.segment, false, partial);
                float y = bed == null ? localWeight * state.droop(g, link.segment, partial) : 0;
                if (Math.abs(x) + Math.abs(z) + Math.abs(y) < .00002f) continue;
                Node b = link.node;
                b.prepare(frame);
                if (!b.shown) continue;
                // 把角色局部的惯性方向变换到这根骨当前的扭转坐标，再绕垂直于尾节的轴弯曲。
                if (bed != null) {
                    if (!bed.turnTail(b.name, link.tangent, x, z, b.local, delta)) continue;
                } else {
                    b.world.transformInverse(lag.set(x * xSign, -y * xSign, -z));
                    link.tangent.cross(lag, axis);
                    float angle = axis.length();
                    if (!Float.isFinite(angle) || angle < .00001f) continue;
                    axis.div(angle);
                    b.beforeExtra(axis);
                    b.local.mul(delta.rotationAxis(angle, axis));
                }
                eulerNear(b.local, b.original, angles);
                if (!angles.isFinite()) continue;
                b.write(angles.x, angles.y, angles.z);
                b.changed = true;
                changed = true;
                b.updateWorld();
            }
        }
    }

    /**
     * 从旋转矩阵按 ZYX 分解，并选择与原动画最近的等价角；跨越正负半圈不会跳边。
     */
    static void eulerNear(Quaternionf q, Vector3f base, Vector3f out) {
        BoneAngles.near(q, base, out);
    }

    static boolean held(EntityMaid maid, String group) {
        return TailInteractionState.ownsTailForCollision(maid.getId(), group)
                || GroomingGeometry.ownsTailForCollision(maid.getUUID(), group);
    }

    int rememberFinal() {
        int count = 0;
        if (changed) for (Group group : groups)
            for (int i = 0; i < group.draws.size(); i++) {
                Node n = group.draws.get(i).node;
                if (n.changed) {
                    n.read(n.finalRotation);
                    count++;
                }
            }
        return count;
    }

    String lateWrite() {
        if (changed) for (Group group : groups)
            for (int i = 0; i < group.draws.size(); i++) {
                Node n = group.draws.get(i).node;
                if (n.changed) {
                    n.read(angles);
                    if (!angles.equals(n.finalRotation, .00001f)) return n.name;
                }
            }
        return "";
    }

    public void restore() {
        if (!changed) return;
        for (Group group : groups)
            for (int i = 0; i < group.draws.size(); i++) {
                Node b = group.draws.get(i).node;
                if (b.changed) {
                    b.write(b.original.x, b.original.y, b.original.z);
                    b.changed = false;
                }
            }
        changed = false;
    }
}
