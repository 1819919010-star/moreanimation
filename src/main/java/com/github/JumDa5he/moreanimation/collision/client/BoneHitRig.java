package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmAccess;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.*;

import static com.github.JumDa5he.moreanimation.collision.HitRegion.*;
import static com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker.ShapeType.*;

/**
 * 代理绑定可见网格的真实父链。尺寸按模型像素定义，世界缩放来自最终绘制矩阵。
 */
final class BoneHitRig {
    enum Profile {
        NATIVE("TLM Bedrock",
                new Shape(HEAD, SPHERE, -4, 3.95f, 3.95f, 3.95f, 0, 0, 0),
                new Shape(CHEST, OBB, -4.8f, 2.95f, 2.4f, 2.5f, 0, 0, 0),
                new Shape(WAIST, OBB, -.4f, 2.65f, 1.9f, 2.05f, 0, 0, 0)),
        GECKO("TLM Gecko",
                new Shape(HEAD, SPHERE, 3.5f, 3.65f, 3.65f, 3.65f, 0, 0, 0),
                new Shape(CHEST, OBB, 6.7f, 3.45f, 3.35f, 2.15f, 0, 0, 0),
                new Shape(WAIST, OBB, .55f, 2.95f, 2.35f, 2.05f, 0, 0, 0)),
        YSM("YSM",
                new Shape(HEAD, SPHERE, 3.5f, 3.6f, 3.6f, 3.6f, 0, 0, 0),
                new Shape(CHEST, OBB, 6.65f, 3.4f, 3.3f, 2.15f, 0, 0, 0),
                new Shape(WAIST, OBB, .55f, 2.95f, 2.3f, 2.05f, 0, 0, 0));
        final String title;
        final Shape head, chest, waist;

        Profile(String title, Shape head, Shape chest, Shape waist) {
            this.title = title;
            this.head = head;
            this.chest = chest;
            this.waist = waist;
        }
    }

    /**
     * 中心、半径与半边长以模型像素计，局部旋转以度计，按骨骼局部 Z、Y、X 顺序施加。
     */
    record Shape(HitRegion region, BoneHitPicker.ShapeType type, float centerY, float rx, float ry, float rz,
                 float degreesX, float degreesY, float degreesZ) {
    }

    interface Transform {
        void capture(BoneHitPose out);
    }

    /** 只有读取器引用运行时模型，下面的节点与形状均为只读资料。 */
    interface Binder {
        Transform bind(Node node);
    }

    record Node(String name, String parent, float x, float y, float z, PalmGeometry palm, FootGeometry shoe,
                boolean hasMesh) implements PalmGeometry.Joint {
    }

    record Binding(Node bone, Node[] chain, Shape shape, Matrix4fc unitToBone, Node pivotBone, int pivotIndex,
                   float anchorX, float anchorY, float anchorZ, AppendagePart part) {
        Binding(Node bone, Node[] chain, Shape shape, Matrix4fc local, Node source, int index) {
            this(bone, chain, shape, local, source, index, 0, 0, 0, null);
        }

        Binding(Node bone, Node[] chain, Shape shape, float x, float y, float z, float rx, float ry, float rz) {
            this(bone, chain, shape, new Matrix4f().translation(x, y, z).rotateZYX((float) Math.toRadians(shape.degreesZ),
                    (float) Math.toRadians(shape.degreesY), (float) Math.toRadians(shape.degreesX)).scale(rx, ry, rz), null, -1);
        }
    }

    private final List<Binding> bindings = new ArrayList<>(HitRegion.values().length);

    Binding[] bindings() {
        return bindings.toArray(Binding[]::new);
    }

    private void add(Map<String, Node> nodes, Node n, Shape shape, float x, float y, float z, float scale) {
        add(nodes, n, shape, x, y, z, scale, 0, 0, 0);
    }

    private void add(Map<String, Node> nodes, Node n, Shape shape, float x, float y, float z, float scale, float ax, float ay, float az) {
        add(nodes, n, shape, x, y, z, scale, ax, ay, az, null);
    }

    private void add(Map<String, Node> nodes, Node n, Shape shape, float x, float y, float z, float scale, float ax, float ay, float az, Node pivotBone) {
        add(nodes, n, shape, x, y, z, scale, ax, ay, az, pivotBone, null);
    }

    private void add(Map<String, Node> nodes, Node n, Shape shape, float x, float y, float z, float scale, float ax, float ay, float az,
                     Node pivotBone, AppendagePart part) {
        if (n == null || ActivePushPullTarget.boneId(shape.region, n.name) < 0) return;
        List<Node> chain = new ArrayList<>();
        Set<Node> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Node ancestor = n; ancestor != null; ancestor = nodes.get(ancestor.parent)) {
            if (!seen.add(ancestor) || chain.size() >= 128) return;
            if (!ancestor.parent.isEmpty() && !nodes.containsKey(ancestor.parent)) return;
            chain.add(ancestor);
        }
        Collections.reverse(chain);
        var binding = new Binding(n, chain.toArray(Node[]::new), shape, x / 16, y / 16, z / 16,
                shape.rx * scale / 16, shape.ry * scale / 16, shape.rz * scale / 16);
        if (part != null) {
            binding = new Binding(n, binding.chain, shape, binding.unitToBone, null, -1, 0, 0, 0, part);
        } else if (shape.region == HEAD) {
            Node neck = null;
            for (var parent = nodes.get(n.parent); parent != null; parent = nodes.get(parent.parent)) {
                if (parent.name.equalsIgnoreCase("neck")) {
                    neck = parent;
                    break;
                }
                // 酒狐的真实颈块由 AllHead 承载。要求它确为当前头的上游且有合理颈高。
                if (neck == null && parent.name.equals("AllHead") && n.y - parent.y > .1f && n.y - parent.y < 4)
                    neck = parent;
            }
            if (neck != null)
                binding = new Binding(n, binding.chain, shape, binding.unitToBone, neck, chain.indexOf(neck));
        } else if (pivotBone != null && chain.contains(pivotBone)) {
            binding = new Binding(n, binding.chain, shape, binding.unitToBone, pivotBone, chain.indexOf(pivotBone));
        } else if (ax != 0 || ay != 0 || az != 0) {
            binding = new Binding(n, binding.chain, shape, binding.unitToBone, null, -1, ax / 16, ay / 16, az / 16, null);
        }
        bindings.add(binding);
    }

    /**
     * 复用原有胶囊求交。短而粗的节段保持径向宽度，接缝只留少量交叠。
     */
    void appendage(Map<String, Node> nodes, Node node, HitRegion region, AppendagePart part, Vector3f start, Vector3f end, float radius) {
        var dir = new Vector3f(end).sub(start);
        float length = dir.length();
        if (!Float.isFinite(length) || length < .01f || !Float.isFinite(radius)) return;
        float pitch = (float) Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, dir.z / length))));
        float roll = (float) Math.toDegrees(Math.atan2(-dir.x, dir.y));
        float half = Math.max(.08f, length * .5f + Math.min(length * .13f, radius * .28f));
        radius = Math.min(radius, half * (region.ear() ? 1.22f : 1.7f));
        var shape = new Shape(region, CAPSULE, 0, radius, half, radius, pitch, 0, roll);
        add(nodes, node, shape, (start.x + end.x) * .5f, (start.y + end.y) * .5f, (start.z + end.z) * .5f, 1, 0, 0, 0, null, part);
    }

    static BoneHitRig nativeRig(Map<String, BedrockPart> parts) {
        var nodes = new HashMap<String, Node>();
        var names = new IdentityHashMap<BedrockPart, String>();
        parts.forEach((name, part) -> names.put(part, name));
        parts.forEach((name, b) -> nodes.put(name, new Node(name, b.parent == null ? "" : names.getOrDefault(b.parent, "?"),
                0, 0, 0, null, null, false)));
        Profile p = Profile.NATIVE;
        BoneHitRig rig = new BoneHitRig();
        Node body = nodes.get("body");
        rig.add(nodes, nodes.get("head"), p.head, 0, p.head.centerY, 0, 1);
        rig.add(nodes, body, p.chest, 0, p.chest.centerY, 0, 1);
        Node hips = first(nodes, "waist", "hips", "pelvis", "lowerBody");
        rig.add(nodes, hips == null ? body : hips, p.waist, 0, p.waist.centerY, 0, 1);
        var reader = new ContactBones.Cubes();
        for (boolean left : new boolean[]{true, false}) {
            String side = left ? "Left" : "Right";
            rig.nativeArm(nodes, parts, names, reader, side, left);
            rig.nativeLeg(nodes, parts, names, reader, side, left);
        }
        AppendageRig.bind(rig, nodes, true, name -> AppendageGeometry.nativePart(parts.get(name), names, reader));
        return rig;
    }

    static Binder nativeBones(Map<String, BedrockPart> parts) {
        return node -> {
            var bone = parts.get(node.name);
            return out -> out.bedrock(bone);
        };
    }

    static Binder geckoBones(AnimatedGeoModel model) {
        return node -> {
            var bone = model.bones().get(node.name);
            return out -> {
                boolean children = !bone.childBonesAreHiddenToo();
                boolean visible = node.hasMesh ? !bone.isHidden() && !bone.cubesAreHidden() : children;
                out.location(bone, visible, children);
            };
        };
    }

    /** 多名女仆可各自包装同一份 GeoModel。核对原始骨对象后才共享标定，禁止跨模型按名称猜测。 */
    static boolean sameGecko(AnimatedGeoModel current, AnimatedGeoModel previous) {
        if (current.geoModel() != previous.geoModel() || current.bones().size() != previous.bones().size()) return false;
        if ((current.head() == null) != (previous.head() == null)) return false;
        if (current.head() != null && current.head().geoBone() != previous.head().geoBone()) return false;
        for (var entry : current.bones().entrySet()) {
            var old = previous.bones().get(entry.getKey());
            if (old == null || entry.getValue().geoBone() != old.geoBone()) return false;
        }
        return true;
    }

    static BoneHitRig gecko(AnimatedGeoModel model) {
        Map<String, Node> nodes = new HashMap<>();
        model.bones().forEach((name, b) -> nodes.put(name, new Node(name, b.geoBone().parent() == null ? "" : b.geoBone().parent().name(),
                b.getPivotX(), b.getPivotY(), b.getPivotZ(), PalmGeometry.gecko(name, b), FootGeometry.gecko(name, b),
                b.geoBone().cubes().getCubeCount() != 0)));
        var rig = humanoid(nodes, Profile.GECKO, model.head() == null ? null : nodes.get(model.head().getName()));
        AppendageRig.bind(rig, nodes, false, name -> AppendageGeometry.gecko(model.bones().get(name)));
        return rig;
    }

    /** 运行时骨骼表和模型资料分开绑定。只有真的绘制 YSM 时才解析这三个只读接口。 */
    static Binder ysmBones(Map<String, Object> raw) {
        return node -> new YsmTransform(raw.get(node.name), node.hasMesh);
    }

    private record YsmTransform(Object bone, boolean hasMesh) implements Transform {
        private static final MethodHandle POSE, CHILDREN_HIDDEN, HIDDEN;

        static {
            try {
                var access = YsmAccess.require();
                var lookup = MethodHandles.publicLookup();
                var flag = MethodType.methodType(boolean.class, Object.class);
                POSE = lookup.unreflect(access.locate).asType(MethodType.methodType(ILocationBone.class, Object.class));
                CHILDREN_HIDDEN = lookup.unreflect(access.childrenHidden).asType(flag);
                HIDDEN = lookup.unreflect(access.hidden).asType(flag);
            } catch (ReflectiveOperationException e) {
                throw new ExceptionInInitializerError(e);
            }
        }

        @Override
        public void capture(BoneHitPose out) {
            try {
                boolean children = !(boolean) CHILDREN_HIDDEN.invokeExact(bone);
                boolean visible = hasMesh ? !(boolean) HIDDEN.invokeExact(bone) : children;
                out.location((ILocationBone) POSE.invokeExact(bone), visible, children);
            } catch (Throwable failure) {
                out.visible = out.children = false;
            }
        }
    }

    static Binding[] ysm(EntityMaid maid, Object runtime, Map<String, Object> raw, Object revision) throws Exception {
        if (raw.isEmpty()) return new Binding[0];
        var methods = YsmAccess.require();
        Map<String, ILocationBone> poses = new HashMap<>();
        for (var entry : raw.entrySet())
            poses.put(entry.getKey(), (ILocationBone) methods.locate.invoke(entry.getValue()));
        return YsmHitHierarchy.bindings(maid.getYsmModelId(), runtime, poses, revision);
    }

    static Binding[] ysmLayout(Map<String, YsmHitHierarchy.Bone> shapes, Set<String> available) {
        Map<String, Node> nodes = new HashMap<>();
        shapes.forEach((key, s) -> {
            if (available.contains(key))
                nodes.put(key, new Node(key, s.parent(), s.x(), s.y(), s.z(), s.palm(), s.shoe(), s.hasMesh()));
        });
        var rig = humanoid(nodes, Profile.YSM, first(nodes, "Head", "head"));
        AppendageRig.bind(rig, nodes, false, key -> shapes.get(key).appendage());
        return rig.bindings();
    }

    private static Node first(Map<String, Node> nodes, String... names) {
        for (String name : names) if (nodes.containsKey(name)) return nodes.get(name);
        return null;
    }

    private static boolean below(Map<String, Node> nodes, Node node, Node parent) {
        if (parent == null) return false;
        for (int depth = 0; node != null && depth < 128; depth++, node = nodes.get(node.parent))
            if (node == parent) return true;
        return false;
    }

    private static BoneHitRig humanoid(Map<String, Node> nodes, Profile p, Node head) {
        BoneHitRig rig = new BoneHitRig();
        Node upper = first(nodes, "UpBody", "UpperBody", "Chest", "Body", "body");
        if (!below(nodes, head, upper)) upper = null;
        Node lower = first(nodes, "DownBody", "LowerBody", "Waist", "Hips", "Hip", "Pelvis");
        float scale = upper != null && head != null ? Math.max(.55f, Math.min(1.6f, (head.y - upper.y) / 12)) : 1;
        rig.add(nodes, head, p.head, 0, p.head.centerY * scale, 0, scale);
        if (upper != null) {
            Node chest = nodes.get("UpperBody");
            if (!below(nodes, chest, upper) || !below(nodes, head, chest)) chest = upper;
            rig.add(nodes, chest, p.chest, upper.x - chest.x, upper.y - chest.y + p.chest.centerY * scale,
                    upper.z - chest.z, scale);
        }
        Node hips = nodes.get("AllBody");
        if (lower == null && upper != null && below(nodes, upper, hips)
                && below(nodes, first(nodes, "LeftLeg", "RightLeg"), hips)) {
            rig.add(nodes, hips, p.waist, upper.x - hips.x, upper.y - hips.y + p.waist.centerY * scale, upper.z - hips.z, scale);
        } else if (lower != null) {
            float x = upper == null ? 0 : upper.x - lower.x, z = upper == null ? 0 : upper.z - lower.z;
            rig.add(nodes, lower, p.waist, x, p.waist.centerY * scale, z, scale);
        }
        for (boolean left : new boolean[]{true, false}) {
            rig.armChain(nodes, p, left);
            rig.legChain(nodes, p, left);
        }
        return rig;
    }

    /**
     * 原生模型的方块已经是该部位的局部空间。仅取长轴明确的主方块，袖摆等独立装饰骨不参与。
     */
    private record Column(float x, float z, float start, float end, float width, float depth) {
        float height() {
            return end - start;
        }

        float y(float fraction) {
            return start + height() * fraction;
        }
    }

    private static Column column(BedrockPart part, IdentityHashMap<BedrockPart, String> names, ContactBones.Cubes reader) {
        if (part == null) return null;
        List<ContactBones.Box> boxes = new ArrayList<>();
        reader.read(part, names, boxes);
        Column best = null;
        for (var box : boxes) {
            var a = box.min();
            var b = box.max();
            float start = a.y * 16, end = b.y * 16, width = (b.x - a.x) * 16, depth = (b.z - a.z) * 16, length = end - start;
            if (length < 1.4f || length > 48 || width <= .1f || depth <= .1f || width > length * 1.3f || depth > length * 1.3f)
                continue;
            var c = new Column((a.x + b.x) * 8, (a.z + b.z) * 8, start, end, width, depth);
            if (best == null || c.height() > best.height()) best = c;
        }
        return best;
    }

    private void nativeArm(Map<String, Node> nodes, Map<String, BedrockPart> parts, IdentityHashMap<BedrockPart, String> names,
                           ContactBones.Cubes reader, String side, boolean left) {
        Node shoulder = first(nodes, "arm" + side, side + "Arm");
        if (shoulder == null) return;
        Column c = column(parts.get(shoulder.name), names, reader);
        if (c == null) return;
        HitRegion upper = left ? LEFT_UPPER_ARM : RIGHT_UPPER_ARM, fore = left ? LEFT_FOREARM : RIGHT_FOREARM, palm = left ? LEFT_HAND : RIGHT_HAND;
        Node elbow = first(nodes, "foreArm" + side, side + "ForeArm", side + "LowerArm");
        if (elbow == null || !below(nodes, elbow, shoulder)) {
            float r = Math.min(c.width, c.depth) * .49f;
            vertical(nodes, shoulder, upper, c, 0, .47f, r, 0);
            vertical(nodes, shoulder, fore, c, .47f, .79f, r, .47f);
            float center = c.y(.885f), palmRadius = Math.min(r * 1.08f, c.height() * .12f);
            sphere(nodes, shoulder, palm, c.x, center, c.z, palmRadius, c.x, c.y(.79f), c.z);
            return;
        }
        vertical(nodes, shoulder, upper, c, 0, 1, Math.min(c.width, c.depth) * .48f, 0);
        Column foreBox = column(parts.get(elbow.name), names, reader);
        if (foreBox == null) return;
        Node hand = first(nodes, "hand" + side, side + "Hand");
        boolean hasHand = hand != null && below(nodes, hand, elbow);
        float r = Math.min(foreBox.width, foreBox.depth) * .48f;
        vertical(nodes, elbow, fore, foreBox, 0, hasHand ? 1 : .76f, r, 0);
        if (hasHand) {
            Column h = column(parts.get(hand.name), names, reader);
            if (h != null)
                sphere(nodes, hand, palm, h.x, h.y(.5f), h.z, Math.min(h.height(), Math.min(h.width, h.depth)) * .51f, 0, 0, 0);
        } else {
            sphere(nodes, elbow, palm, foreBox.x, foreBox.y(.88f), foreBox.z, Math.min(r, foreBox.height() * .15f),
                    foreBox.x, foreBox.y(.76f), foreBox.z);
        }
    }

    private void vertical(Map<String, Node> nodes, Node n, HitRegion region, Column c, float start, float end, float radius, float anchor) {
        float half = c.height() * (end - start) * .5f;
        radius = Math.min(radius, half * .9f);
        add(nodes, n, new Shape(region, CAPSULE, 0, radius, half, radius, 0, 0, 0), c.x, c.y((start + end) * .5f), c.z, 1,
                anchor == 0 ? 0 : c.x, anchor == 0 ? 0 : c.y(anchor), anchor == 0 ? 0 : c.z);
    }

    private void nativeLeg(Map<String, Node> nodes, Map<String, BedrockPart> parts, IdentityHashMap<BedrockPart, String> names,
                           ContactBones.Cubes reader, String side, boolean left) {
        Node hip = first(nodes, "leg" + side, side + "Leg", side + "Thigh");
        if (hip == null) return;
        Column upper = column(parts.get(hip.name), names, reader);
        if (upper == null) return;
        HitRegion thigh = left ? LEFT_THIGH : RIGHT_THIGH, shin = left ? LEFT_SHIN : RIGHT_SHIN, foot = left ? LEFT_FOOT : RIGHT_FOOT;
        Node knee = first(nodes, "lowerLeg" + side, side + "LowerLeg", side + "Shin");
        if (knee == null || !below(nodes, knee, hip)) {
            float radius = Math.min(upper.width, upper.depth) * .485f;
            vertical(nodes, hip, thigh, upper, 0, .45f, radius, 0);
            vertical(nodes, hip, shin, upper, .45f, .79f, radius, .45f);
            rigidFoot(nodes, hip, foot, upper, .79f);
            return;
        }
        vertical(nodes, hip, thigh, upper, 0, 1, Math.min(upper.width, upper.depth) * .485f, 0);
        Column lower = column(parts.get(knee.name), names, reader);
        if (lower == null) return;
        Node ankle = first(nodes, "foot" + side, side + "Foot");
        boolean hasFoot = below(nodes, ankle, knee);
        vertical(nodes, knee, shin, lower, 0, hasFoot ? 1 : .77f, Math.min(lower.width, lower.depth) * .475f, 0);
        if (!hasFoot) {
            rigidFoot(nodes, knee, foot, lower, .77f);
            return;
        }
        var boxes = new ArrayList<ContactBones.Box>();
        reader.read(parts.get(ankle.name), names, boxes);
        var shoe = FootGeometry.nativeShoe(boxes);
        if (shoe != null) footBox(nodes, ankle, foot, shoe, 0, 0, 0, 1, null);
    }

    private void rigidFoot(Map<String, Node> nodes, Node owner, HitRegion foot, Column c, float start) {
        float half = c.height() * (1 - start) * .5f;
        add(nodes, owner, new Shape(foot, OBB, 0, c.width * .48f, half * .95f, c.depth * .48f, 0, 0, 0),
                c.x, c.end - half, c.z, 1, c.x, c.y(start), c.z);
    }

    private void footBox(Map<String, Node> nodes, Node owner, HitRegion region, FootGeometry shoe,
                         float ax, float ay, float az, float inset, Node ankleParent) {
        // 略缩到鞋面内部，避免相邻双脚或鞋底贴地时命中地面以下。
        add(nodes, owner, new Shape(region, OBB, 0, (shoe.x1() - shoe.x0()) * .49f * inset, (shoe.y1() - shoe.y0()) * .48f * inset,
                        (shoe.z1() - shoe.z0()) * .49f * inset, 0, 0, 0),
                shoe.x() - owner.x, shoe.y() - owner.y, shoe.z() - owner.z, 1, ax, ay, az, ankleParent);
    }

    private void legChain(Map<String, Node> nodes, Profile p, boolean left) {
        String side = left ? "Left" : "Right";
        Node hip = first(nodes, side + "Leg", side + "Thigh"), knee = first(nodes, side + "LowerLeg", side + "Shin"), ankle = nodes.get(side + "Foot");
        if (hip == null || knee == null || !below(nodes, knee, hip)) return;
        float thigh = distance(hip, knee);
        if (thigh < 1 || thigh > 40) return;
        float upperRadius = thigh * (p == Profile.YSM ? .210f : .215f);
        segment(nodes, hip, knee, left ? LEFT_THIGH : RIGHT_THIGH, .015f, .98f, upperRadius);
        if (!below(nodes, ankle, knee)) ankle = null;
        var binding = FootGeometry.resolve(side, knee.name, ankle == null ? null : ankle.name,
                ankle == null ? 0 : ankle.x, ankle == null ? 0 : ankle.y, ankle == null ? 0 : ankle.z,
                name -> {
                    var n = nodes.get(name);
                    return n == null ? null : n.shoe;
                },
                name -> {
                    var n = nodes.get(name);
                    return n == null ? null : n.parent;
                });
        var shoe = binding == null ? null : binding.shoe();
        Node carrier = binding == null ? null : nodes.get(binding.carrier());
        if (carrier == knee && ankle != null && !shoe.near(ankle.x, ankle.y, ankle.z)) ankle = null;
        if (ankle == null && shoe == null) return;
        // 空踝定位器可能停在远处的动作准备位置，不用它在模型外画出细长小腿。
        if (ankle != null && shoe == null && distance(knee, ankle) > thigh * 1.85f) return;
        float ax = ankle == null ? shoe.x() : ankle.x, ay = ankle == null ? shoe.y1() : ankle.y, az = ankle == null ? shoe.z() : ankle.z;
        float shin = length(ax - knee.x, ay - knee.y, az - knee.z);
        if (shin < 1 || shin > 40) return;
        float lowerRadius = shin * (p == Profile.YSM ? .180f : .185f);
        segment(nodes, knee, ax - knee.x, ay - knee.y, az - knee.z, left ? LEFT_SHIN : RIGHT_SHIN, .015f, .955f, lowerRadius);
        if (shoe != null)
            footBox(nodes, carrier, left ? LEFT_FOOT : RIGHT_FOOT, shoe, ax - carrier.x, ay - carrier.y, az - carrier.z,
                    p == Profile.YSM ? .99f : 1, carrier != ankle && carrier != knee ? ankle : null);
    }

    private void sphere(Map<String, Node> nodes, Node n, HitRegion region, float x, float y, float z, float r, float ax, float ay, float az) {
        if (r <= .1f) return;
        add(nodes, n, new Shape(region, SPHERE, 0, r, r, r, 0, 0, 0), x, y, z, 1, ax, ay, az);
    }

    private void armChain(Map<String, Node> nodes, Profile p, boolean left) {
        String side = left ? "Left" : "Right";
        Node s = nodes.get(side + "Arm"), e = first(nodes, side + "ForeArm", side + "LowerArm"), h = nodes.get(side + "Hand");
        if (h == null) h = first(nodes, side + "Wrist", "Wrist" + side, side + "HandLocator");
        if (s == null || e == null || !below(nodes, e, s)) return;
        float length = distance(s, e);
        if (length < 1 || length > 32) return;
        float scale = length / 5.515f;
        float upperRadius = (p == Profile.YSM ? 1.49f : 1.52f) * scale;
        segment(nodes, s, e, left ? LEFT_UPPER_ARM : RIGHT_UPPER_ARM, .025f, .976f, upperRadius);
        if (!below(nodes, h, e)) h = null;
        var palm = e.palm;
        // 没有可见手块的远端动作定位器不能用来测量前臂长度。
        if (h != null && h.palm == null && distance(e, h) > length * 1.85f) h = null;
        boolean parentCarries = palm != null && (h == null || palm.coversWrist(h.x, h.y, h.z, h.palm));
        if (!parentCarries && (h == null || h.palm == null)) {
            var distal = PalmGeometry.distal(nodes, side, s, e);
            if (distal != null) {
                if (distal.bone() == e) {
                    parentCarries = true;
                    palm = distal.point();
                    h = null;
                } else h = distal.bone();
            }
        }
        if (!parentCarries && h == null) return;
        float tx = parentCarries ? palm.x() : h.x, ty = parentCarries ? palm.y() : h.y, tz = parentCarries ? palm.z() : h.z;
        float lower = length(tx - e.x, ty - e.y, tz - e.z);
        if (lower < 1 || lower > 36) return;
        float r = (p == Profile.YSM ? 1.40f : 1.43f) * scale;
        segment(nodes, e, tx - e.x, ty - e.y, tz - e.z, left ? LEFT_FOREARM : RIGHT_FOREARM, .015f, 1 - r * .88f / lower, r);
        HitRegion hand = left ? LEFT_HAND : RIGHT_HAND;
        float radius = (p == Profile.YSM ? 1.49f : 1.51f) * scale;
        if (parentCarries) {
            // 九尾酒狐的可见手掌长在前臂，道具定位骨可独自转动或被隐藏。
            sphere(nodes, e, hand, tx - e.x, ty - e.y, tz - e.z, Math.min(radius, palm.radius()),
                    h == null ? tx - e.x : h.x - e.x, h == null ? ty - e.y : h.y - e.y, h == null ? tz - e.z : h.z - e.z);
        } else if (h.palm != null) {
            sphere(nodes, h, hand, h.palm.x() - h.x, h.palm.y() - h.y, h.palm.z() - h.z, Math.min(radius, h.palm.radius()), 0, 0, 0);
        }
    }

    private static float distance(Node a, Node b) {
        return length(a.x - b.x, a.y - b.y, a.z - b.z);
    }

    private static float length(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    /**
     * 两端来自真实关节的绑定距离，整个胶囊随近端骨的最终矩阵旋转。
     */
    private void segment(Map<String, Node> nodes, Node from, Node to, HitRegion region, float near, float far, float radius) {
        segment(nodes, from, to.x - from.x, to.y - from.y, to.z - from.z, region, near, far, radius);
    }

    private void segment(Map<String, Node> nodes, Node from, float x, float y, float z, HitRegion region, float near, float far, float radius) {
        float length = length(x, y, z);
        if (length < .2f || far <= near) return;
        float half = length * (far - near) * .5f, mid = (near + far) * .5f;
        radius = Math.min(radius, half * .94f);
        float pitch = (float) Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, z / length))));
        float roll = (float) Math.toDegrees(Math.atan2(-x, y));
        add(nodes, from, new Shape(region, CAPSULE, 0, radius, half, radius, pitch, 0, roll), x * mid, y * mid, z * mid, 1);
    }
}
