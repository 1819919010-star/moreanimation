package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.tears.TearProfile;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmTearProfiles;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeAnchors;
import com.github.JumDa5he.moreanimation.client.GeckoTailAnchors;
import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.client.render.BoneGeometry;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.*;

/**
 * 绑定时解析一次骨树和尾毛方块；各后端共用以实体为原点的接触求解。
 */
final class ContactBones {
    interface Access {
        void append(Matrix4f matrix);

        void rotation(Vector3f out);

        void rotate(Vector3f value);

        void position(Vector3f out);

        void move(Vector3f value);

        void offset(Vector3f parentDelta, Vector3f out);

        boolean childrenVisible();

        boolean visible();
    }

    static final class Node implements PalmGeometry.Joint {
        final String name, parentName;
        Node parent;
        private Node firstChild, nextSibling;

        void attach(Node parent) {
            this.parent = parent;
            if (parent != null) {
                nextSibling = parent.firstChild;
                parent.firstChild = this;
            }
        }

        /** 只有已经求过世界姿态的分支才可能持有待刷新的下级矩阵。 */
        void invalidate(long current) {
            if (stamp != current) return;
            stamp = 0;
            for (Node child = firstChild; child != null; child = child.nextSibling) child.invalidate(current);
        }

        final Access pose;
        final Vector3f pivot;
        final List<Box> boxes;
        boolean hasMesh;
        PalmGeometry palm;
        long stamp;
        boolean shown;
        final Matrix4f world = new Matrix4f();

        public String name() {
            return name;
        }

        public String parent() {
            return parentName;
        }

        public float x() {
            return pivot.x * 16;
        }

        public float y() {
            return pivot.y * 16;
        }

        public float z() {
            return pivot.z * 16;
        }

        public boolean hasMesh() {
            return hasMesh;
        }

        public PalmGeometry palm() {
            return palm;
        }

        Node(String name, String parentName, Access pose, Vector3f pivot, List<Box> boxes) {
            this.name = name;
            this.parentName = parentName;
            this.pose = pose;
            this.pivot = pivot;
            this.boxes = boxes;
            hasMesh = !boxes.isEmpty();
        }
    }

    /**
     * 单个真实方块的局部包围盒，只用于选接触面，最终目标始终保留原动画给出的相对位置。
     */
    record Box(Vector3f min, Vector3f max) {
        static Box points(List<Vector3f> corners) {
            var min = new Vector3f(Float.POSITIVE_INFINITY);
            var max = new Vector3f(Float.NEGATIVE_INFINITY);
            for (var v : corners) {
                min.min(v);
                max.max(v);
            }
            return new Box(min, max);
        }

        void closest(Vector3f p, Vector3f out) {
            out.set(p).max(min).min(max);
        }
    }

    abstract static class Location implements Access {
        final ILocationBone bone;

        Location(ILocationBone bone) {
            this.bone = bone;
        }

        public void append(Matrix4f m) {
            BoneGeometry.append(m, bone);
        }

        public void rotation(Vector3f v) {
            v.set(bone.getRotationX(), bone.getRotationY(), bone.getRotationZ());
        }

        public void position(Vector3f v) {
            v.set(bone.getPositionX(), bone.getPositionY(), bone.getPositionZ());
        }

        public void offset(Vector3f v, Vector3f out) {
            out.set(-16 * v.x, 16 * v.y, 16 * v.z);
        }
    }

    final Map<String, Node> nodes;
    final TailGroups.Layout tails;
    private final java.util.function.Function<String, TearProfile.Face> face;

    private ContactBones(Map<String, Node> nodes, TailGroups.Layout tails,
                         java.util.function.Function<String, TearProfile.Face> face) {
        this.face = face;
        this.nodes = nodes;
        this.tails = tails;
        for (var n : nodes.values()) n.attach(nodes.get(n.parentName));
    }
    TearProfile.Face face(String head) {
        return face.apply(head);
    }


    static ContactBones gecko(AnimatedGeoModel model) {
        var tails = GeckoTailAnchors.layout(model);
        var nodes = new HashMap<String, Node>();
        var parts = model.bones();
        for (var b : parts.values()) {
            var mesh = b.geoBone().cubes();
            var boxes = new ArrayList<Box>();
            if (tails.bindings().containsKey(b.getName()) || armName(b.getName()) || BlanketLegContact.needsEnd(b.getName(), parts))
                for (int i = 0; i < mesh.getCubeCount(); i++) {
                    boxes.add(Box.points(Arrays.asList(BoneGeometry.corners(mesh, i))));
                }
            var access = new Location(b) {
                public boolean visible() {
                    return !b.isHidden() && !b.cubesAreHidden();
                }

                public boolean childrenVisible() {
                    return !b.childBonesAreHiddenToo();
                }

                public void rotate(Vector3f v) {
                    b.setRotationX(v.x);
                    b.setRotationY(v.y);
                    b.setRotationZ(v.z);
                }

                public void move(Vector3f v) {
                    b.setPositionX(v.x);
                    b.setPositionY(v.y);
                    b.setPositionZ(v.z);
                }
            };
            String parent = b.geoBone().parent() == null ? "" : b.geoBone().parent().name();
            nodes.put(b.getName(), new Node(b.getName(), parent, access, pivot(b), boxes));
            nodes.get(b.getName()).hasMesh = mesh.getCubeCount() != 0;
            nodes.get(b.getName()).palm = PalmGeometry.gecko(b.getName(), b);
        }
        return new ContactBones(nodes, tails, name -> TearProfile.geckoGeometry(model).face());
    }

    private static boolean armName(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "armleft", "armright", "leftarm", "rightarm", "leftforearm", "rightforearm",
                 "leftlowerarm", "rightlowerarm", "forearmleft", "forearmright" -> true;
            default -> false;
        };
    }

    private static Vector3f pivot(ILocationBone b) {
        return new Vector3f(b.getPivotX(), b.getPivotY(), b.getPivotZ()).div(16);
    }

    static ContactBones bedrock(Map<String, BedrockPart> parts) {
        var named = new IdentityHashMap<BedrockPart, String>();
        parts.forEach((n, b) -> named.put(b, n));
        var tree = new ArrayList<TailGroups.Node>();
        parts.forEach((n, b) -> tree.add(new TailGroups.Node(n, named.getOrDefault(b.parent, ""), !b.cubes.isEmpty()
                || b.children.stream().anyMatch(c -> !named.containsKey(c) && !c.cubes.isEmpty()))));
        var tails = TailGroups.build(tree);
        var nodes = new HashMap<String, Node>();
        var reader = new Cubes();
        parts.forEach((name, b) -> {
            var boxes = new ArrayList<Box>();
            if (tails.bindings().containsKey(name) || armName(name) || name.equals("legLeft") || name.equals("legRight")
                    || BlanketLegContact.needsEnd(name, parts))
                reader.read(b, named, boxes);
            var access = new Access() {
                public void append(Matrix4f m) {
                    m.translate(b.x / 16 + b.offsetX, b.y / 16 + b.offsetY, b.z / 16 + b.offsetZ)
                            .rotateZYX(b.zRot, b.yRot, b.xRot).rotate(b.additionalQuaternion).scale(b.xScale, b.yScale, b.zScale);
                }

                public void rotation(Vector3f v) {
                    v.set(b.xRot, b.yRot, b.zRot);
                }

                public void rotate(Vector3f v) {
                    b.xRot = v.x;
                    b.yRot = v.y;
                    b.zRot = v.z;
                }

                public void position(Vector3f v) {
                    v.set(b.x, b.y, b.z);
                }

                public void move(Vector3f v) {
                    b.x = v.x;
                    b.y = v.y;
                    b.z = v.z;
                }

                public void offset(Vector3f v, Vector3f out) {
                    out.set(v).mul(16);
                }

                public boolean visible() {
                    return b.visible;
                }

                public boolean childrenVisible() {
                    return b.visible;
                }
            };
            nodes.put(name, new Node(name, named.getOrDefault(b.parent, ""), access, new Vector3f(), boxes));
            nodes.get(name).hasMesh = !b.cubes.isEmpty() || b.children.stream().anyMatch(c -> !named.containsKey(c) && !c.cubes.isEmpty());
        });
        return new ContactBones(nodes, tails, name -> FaceCakeAnchors.face(parts.get(name)));
    }

    static final class Cubes implements VertexConsumer {
        final PoseStack p = new PoseStack();
        final Vector3f[] normals = new Vector3f[6];
        final List<Vector3f> corners = new ArrayList<>(24);

        Cubes() {
            Arrays.setAll(normals, i -> new Vector3f());
        }

        void read(BedrockPart b, IdentityHashMap<BedrockPart, String> named, List<Box> boxes) {
            for (var cube : b.cubes) {
                corners.clear();
                cube.compile(p.last(), normals, this, 0, 0, 1, 1, 1, 1);
                if (!corners.isEmpty()) boxes.add(Box.points(corners));
            }
            for (var child : b.children)
                if (!named.containsKey(child)) {
                    p.pushPose();
                    child.translateAndRotateAndScale(p);
                    read(child, named, boxes);
                    p.popPose();
                }
        }

        public VertexConsumer addVertex(float x, float y, float z) {
            corners.add(new Vector3f((float) x, (float) y, (float) z));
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

    static ContactBones ysm(EntityMaid maid, Object runtime, Map<String, Object> actual) throws Exception {
        if (actual.isEmpty()) return null;
        var methods = GroomingYsm.contactAccess();
        var pose = new HashMap<String, ILocationBone>();
        for (var e : actual.entrySet()) pose.put(e.getKey(), (ILocationBone) methods.pose().invoke(e.getValue()));
        var shapes = GroomingYsm.geometry(runtime, maid.getYsmModelId(), pose, actual.values().iterator().next());
        if (shapes == null) return null;
        var tree = new ArrayList<TailGroups.Node>();
        shapes.forEach((n, s) -> tree.add(new TailGroups.Node(n, s.parent(), !s.cubes().isEmpty())));
        var tails = TailGroups.build(tree);
        var lookup = MethodHandles.publicLookup();
        var setters = new MethodHandle[6];
        for (int i = 0; i < 6; i++)
            setters[i] = lookup.unreflect(methods.setters()[i]).asType(MethodType.methodType(void.class, Object.class, float.class));
        var bool = MethodType.methodType(boolean.class, Object.class);
        var hidden = lookup.unreflect(methods.hidden()).asType(bool);
        var childHidden = lookup.unreflect(methods.childrenHidden()).asType(bool);
        var nodes = new HashMap<String, Node>();
        for (var s : shapes.values()) {
            var b = pose.get(s.name());
            var raw = actual.get(s.name());
            if (b == null || raw == null) continue;
            var boxes = new ArrayList<Box>();
            if (tails.bindings().containsKey(s.name()) || armName(s.name()) || BlanketLegContact.needsEnd(s.name(), shapes))
                for (var corners : s.cubes()) boxes.add(Box.points(Arrays.asList(corners)));
            var access = new Location(b) {
                void write(int axis, float value) {
                    try {
                        setters[axis].invokeExact(raw, value);
                    } catch (Throwable e) {
                        throw new IllegalStateException(e);
                    }
                }

                boolean shown(MethodHandle method) {
                    try {
                        return !(boolean) method.invokeExact(raw);
                    } catch (Throwable e) {
                        throw new IllegalStateException(e);
                    }
                }

                public boolean visible() {
                    return shown(hidden);
                }

                public boolean childrenVisible() {
                    return shown(childHidden);
                }

                public void rotate(Vector3f v) {
                    write(0, v.x);
                    write(1, v.y);
                    write(2, v.z);
                }

                public void move(Vector3f v) {
                    write(3, v.x);
                    write(4, v.y);
                    write(5, v.z);
                }
            };
            nodes.put(s.name(), new Node(s.name(), s.parent(), access, pivot(b), boxes));
            nodes.get(s.name()).hasMesh = !s.cubes().isEmpty();
            nodes.get(s.name()).palm = PalmGeometry.archived(s.name(), s);
        }
        String modelId = maid.getYsmModelId();
        var revision = actual.get("Head");
        // 已有骨架上按需取脸部几何，普通碰撞不解析脸部，也不重复构造映射。
        return new ContactBones(nodes, tails, name -> YsmTearProfiles.geometry(runtime, revision, modelId, pose).face());
    }
}
