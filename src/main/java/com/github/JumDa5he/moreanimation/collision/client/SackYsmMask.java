package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.compat.ysm.YsmAccess;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.JumDa5he.moreanimation.sack.client.SackHeadProfile;
import com.github.JumDa5he.moreanimation.sack.client.SackRender;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.ILocationModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/**
 * 原生绘制读取姿态数组时提供单次绘制副本，模型自己的变换、可见性和碰撞快照始终保留原值。
 */
public final class SackYsmMask {
    private record Node(Object raw, ILocationBone pose, int offset) {
    }

    private record Patch(int offset, boolean subtree) {
    }

    private static final int STRIDE = 12;

    private record FringeRig(String hair, String left, String right, List<String> landmarks) {
    }

    private static final List<FringeRig> FRINGE_RIGS = List.of(
            new FringeRig("BaseHair", "MLeftSideHair", "MRightSideHair", List.of("Head", "Hair", "BaseHair", "MBangs", "bone5")),
            new FringeRig("hair", "LeftEar", "RightEar", List.of("Head", "hair", "MLongHair", "FLongHair", "bone5", "bone6")));

    private static final class Layout {
        final Map<?, ?> source;
        final Object first;
        final String id;
        final List<ILocationBone> chain;
        final Patch[] patches;
        float[] opened, closed;

        Layout(Map<?, ?> source, Object first, String id, List<ILocationBone> chain, List<Patch> patches) {
            this.source = source;
            this.first = first;
            this.id = id;
            this.chain = List.copyOf(chain);
            this.patches = patches.toArray(Patch[]::new);
        }
    }

    private static final Map<Object, Layout> CACHE = new IdentityHashMap<>();
    private static Field offset;
    private static Object drawing;
    private static Layout layout;
    private static boolean reported;

    private SackYsmMask() {
    }

    public static void clear() {
        CACHE.clear();
        finish();
        fallback = new float[0];
        reported = false;
    }

    public static void finish() {
        drawing = null;
        layout = null;
    }

    public static void prepare(EntityMaid maid, Object runtime, Map<?, ?> source, Method name, PoseStack stack) {
        if (!SackRender.draws(maid)) return;
        finish();
        SackRender.acknowledgeYsm();
        drawing = runtime;
        if (source.isEmpty() || source.size() > 8192) return;
        try {
            Object first = source.values().iterator().next();
            Layout binding = CACHE.get(runtime);
            if (binding == null || binding.first != first || binding.source != source || !binding.id.equals(maid.getYsmModelId())) {
                try {
                    binding = bind(maid, runtime, source, first, name);
                } catch (Exception | LinkageError unavailable) {
                    if (!reported)
                        org.apache.logging.log4j.LogManager.getLogger().warn("当前模型缺少麻袋头部绑定资料，已缓存降级结果", unavailable);
                    reported = true;
                    binding = new Layout(source, first, maid.getYsmModelId(), List.of(), List.of());
                }
                if (CACHE.size() >= 40) CACHE.clear();
                CACHE.put(runtime, binding);
            }
            layout = binding;
            if (binding.chain.isEmpty()) return;
            stack.pushPose();
            try {
                for (int i = 0; i < binding.chain.size(); i++) {
                    var bone = binding.chain.get(i);
                    if (RenderUtils.prepMatrixForBone(stack, bone)) return;
                    if (i == 0 || i == binding.chain.size() - 1)
                        SackRender.pivot(stack, bone.getPivotX() / 16, bone.getPivotY() / 16, bone.getPivotZ() / 16, i == binding.chain.size() - 1);
                }
            } finally {
                stack.popPose();
            }
        } catch (Exception | LinkageError ex) {
            if (!reported)
                org.apache.logging.log4j.LogManager.getLogger().warn("麻袋无法读取这套模型的头部父链，仅保留封闭袋身", ex);
            reported = true;
        }
    }

    private static Layout bind(EntityMaid maid, Object runtime, Map<?, ?> source, Object first, Method name) throws Exception {
        var access = YsmAccess.require();
        if (offset == null) offset = access.bufferOffset();
        var nodes = new HashMap<String, Node>();
        var poses = new HashMap<String, ILocationBone>();
        for (var raw : source.values()) {
            String n = (String) name.invoke(raw);
            if (access.locate.invoke(raw) instanceof ILocationBone pose) {
                nodes.put(n, new Node(raw, pose, offset.getInt(raw)));
                poses.put(n, pose);
            }
        }
        var hierarchy = YsmHitHierarchy.find(maid.getYsmModelId(), runtime, poses, first);
        var head = SackHeadProfile.head(nodes);
        List<? extends ILocationBone> locatorChain = access.location.invoke(runtime) instanceof ILocationModel m ? m.headBones() : List.of();
        if (head == null && !locatorChain.isEmpty()) {
            var last = locatorChain.get(locatorChain.size() - 1);
            for (var node : nodes.values())
                if (node.pose == last) {
                    head = node;
                    break;
                }
        }
        var ancestors = new LinkedList<String>();
        if (head != null) {
            String current = (String) name.invoke(head.raw);
            while (current != null && !current.isEmpty() && ancestors.size() < 64 && !ancestors.contains(current)) {
                ancestors.addFirst(current);
                var record = hierarchy.get(current);
                current = record == null ? null : record.parent();
            }
        }
        var chain = new ArrayList<ILocationBone>();
        var root = ancestors.isEmpty() ? null : hierarchy.get(ancestors.getFirst());
        boolean rooted = root != null && root.parent().isEmpty() && nodes.keySet().containsAll(ancestors);
        if (rooted) {
            for (String n : ancestors) chain.add(nodes.get(n).pose);
        } else {
            chain.addAll(locatorChain);
        }
        List<Patch> patches = new ArrayList<>();
        boolean complete = rooted && nodes.keySet().stream().allMatch(hierarchy::containsKey);
        if (complete) {
            // 只处理头的祖先以及父链两侧的分叉，头发和表情子树由原生渲染器自行遍历。
            var parentSet = new HashSet<>(ancestors);
            for (var e : nodes.entrySet()) {
                String n = e.getKey(), parent = hierarchy.get(n).parent();
                if (e.getValue() == head || head != null && parent.equals(ancestors.getLast())) continue;
                if (parentSet.contains(n)) {
                    // 酒狐 AllHead 自带颈部几何；只保留它自身，旁支仍按原规则遮蔽。
                    if (!neckCarrier(n)) patches.add(new Patch(e.getValue().offset, false));
                } else if (parent.isEmpty() || parentSet.contains(parent))
                    patches.add(new Patch(e.getValue().offset, true));
            }
        } else {
            // 加密模型可能只暴露定位器。对能证明归属的头部子树逐项保留，其余只遮蔽自身几何。
            String headName = head == null ? "" : (String) name.invoke(head.raw);
            var fringe = archivedFringe(poses, hierarchy);
            for (var e : nodes.entrySet()) {
                String n = e.getKey();
                if (ancestors.contains(n) && neckCarrier(n) || visibleHeadPart(n, headName, hierarchy, nodes, head, fringe))
                    continue;
                patches.add(new Patch(e.getValue().offset, false));
            }
        }
        return new Layout(source, first, maid.getYsmModelId(), chain, patches);
    }

    private static Set<String> archivedFringe(Map<String, ILocationBone> poses, Map<String, YsmHitHierarchy.Bone> hierarchy) {
        if (!poses.containsKey("bone5") || !poses.containsKey("Head")) return Set.of();
        Set<String> visible = new HashSet<>();
        Set<String> conflicts = new HashSet<>();
        try {
            for (var profile : GroomingYsm.referenceGeometries()) {
                var fringe = profile.get("bone5");
                if (fringe == null || fringe.cubes().isEmpty()) continue;
                var rig = FRINGE_RIGS.stream().filter(r -> r.hair.equals(fringe.parent())).findFirst().orElse(null);
                if (rig == null || !poses.keySet().containsAll(rig.landmarks) || !profile.keySet().containsAll(rig.landmarks)
                        || !poses.containsKey(rig.left) || !poses.containsKey(rig.right)
                        || !profile.containsKey(rig.left) || !profile.containsKey(rig.right)) continue;
                var head = poses.get("Head");
                var origin = profile.get("Head").pivot();
                float span = profile.get(rig.left).pivot().x - profile.get(rig.right).pivot().x;
                float scale = (poses.get(rig.left).getPivotX() - poses.get(rig.right).getPivotX()) / span;
                if (!(scale >= .1f && scale <= 10)) continue;
                if (!samePivot(poses.get(rig.left), profile.get(rig.left), head, origin, scale)
                        || !samePivot(poses.get(rig.right), profile.get(rig.right), head, origin, scale)
                        || !rig.landmarks.stream().allMatch(n -> samePivot(poses.get(n), profile.get(n), head, origin, scale)))
                    continue;
                // 已知的父链优先。其他皮肤同名的仪表盘或身体零件不能随刘海一起露出。
                if (!matchesBranch("bone5", "Head", profile, hierarchy)) continue;
                visible.add("bone5");
                for (var part : profile.values()) {
                    var pose = poses.get(part.name());
                    if (pose == null || part.name().equals("bone5") || !samePivot(pose, part, head, origin, scale))
                        continue;
                    if (matchesBranch(part.name(), "bone5", profile, hierarchy)) visible.add(part.name());
                    else conflicts.add(part.name());
                }
            }
        } catch (Exception unavailable) {
            // 可选骨架资料不可读时，仍使用当前模型已经提供的父链。
        }
        // 同枢轴、同名的附属零件在两套匹配资料中归属相反时，不靠猜测放行。
        visible.removeAll(conflicts);
        return visible;
    }

    private static boolean samePivot(ILocationBone actual, GroomingYsm.Shape reference, ILocationBone head,
                                     org.joml.Vector3f origin, float scale) {
        var p = reference.pivot();
        float tolerance = .035f * Math.max(1, scale);
        return Math.abs((p.x - origin.x) * scale - (actual.getPivotX() - head.getPivotX())) <= tolerance
                && Math.abs((p.y - origin.y) * scale - (actual.getPivotY() - head.getPivotY())) <= tolerance
                && Math.abs((p.z - origin.z) * scale - (actual.getPivotZ() - head.getPivotZ())) <= tolerance;
    }

    private static boolean matchesBranch(String name, String ancestor, Map<String, GroomingYsm.Shape> profile,
                                         Map<String, YsmHitHierarchy.Bone> hierarchy) {
        for (int i = 0; i < 64 && !name.isEmpty(); i++) {
            if (name.equals(ancestor)) return true;
            var bone = profile.get(name);
            if (bone == null) return false;
            var actual = hierarchy.get(name);
            if (actual != null && !actual.parent().equals(bone.parent())) return false;
            name = bone.parent();
        }
        return false;
    }

    private static boolean visibleHeadPart(String name, String headName, Map<String, YsmHitHierarchy.Bone> hierarchy,
                                           Map<String, Node> nodes, Node head, Set<String> fringe) {
        String current = name;
        boolean cosmetic = false;
        for (int depth = 0; depth < 64 && !current.isEmpty(); depth++) {
            if (current.equals(headName)) return true;
            var node = nodes.get(current);
            if (node != null) cosmetic |= fringe.contains(current) || facial(current, node, head);
            var bone = hierarchy.get(current);
            if (bone == null) {
                // 资料在任一中间层断开时，匿名几何也可以沿已知的眼睛、发组归属保留。
                return cosmetic;
            }
            current = bone.parent();
        }
        return false;
    }

    private static boolean neckCarrier(String name) {
        return name.equalsIgnoreCase("AllHead") || name.equalsIgnoreCase("neck") || name.equals("首") || name.equals("脖子");
    }

    private static boolean facial(String n, Node node, Node head) {
        if (head == null) return false;
        if (node == head) return true;
        String normalized = n.toLowerCase(Locale.ROOT);
        if (neckCarrier(n) && Math.abs(node.pose.getPivotY() - head.pose.getPivotY()) <= 2) return true;
        // 独立眼珠、高光和刘海可以共用低于头骨的控制点；只放行原生显隐，不把隐藏的部件点亮。
        if (normalized.contains("tail") || normalized.contains("foxbody") || normalized.contains("尾巴")) return false;
        if (normalized.contains("eyedot") || normalized.contains("eyelid") || normalized.contains("eyelash")
                || normalized.contains("pupil") || normalized.contains("iris") || normalized.contains("eyeglow")
                || normalized.contains("eyelight") || normalized.contains("catchlight")
                || normalized.contains("瞳") || normalized.contains("眼睛") || normalized.contains("眼高光"))
            return true;
        if (normalized.equals("hair") || normalized.contains("basehair") || normalized.contains("longhair")
                || normalized.contains("righthair") || normalized.contains("lefthair") || normalized.contains("sidehair")
                || normalized.contains("fronthair") || normalized.contains("backhair") || normalized.contains("侧发")
                || normalized.contains("側髮") || normalized.contains("もみあげ")) return true;
        if (normalized.contains("bangs") || normalized.contains("fringe") || normalized.contains("forelock")
                || normalized.contains("刘海") || normalized.contains("劉海") || normalized.contains("前髪")
                || normalized.contains("前发") || normalized.contains("前髮")) return true;
        if (node.pose.getPivotY() < head.pose.getPivotY() - 1) return false;
        return normalized.contains("eye") || normalized.contains("mouth") || normalized.contains("hair")
                || normalized.contains("brow") || normalized.contains("face") || normalized.contains("ear")
                || normalized.contains("cheek") || normalized.contains("瞳") || normalized.contains("耳");
    }

    public static float[] drawArray(Object runtime, float[] original) {
        if (runtime != drawing || !SackRender.active()) return original;
        if (original.length == 0 || original.length % STRIDE != 0) return original;
        if (layout == null || layout.chain.isEmpty() && layout.patches.length == 0)
            return closedFallback(original.length);
        if (!SackRender.open()) {
            if (layout.closed == null || layout.closed.length != original.length)
                layout.closed = closed(original.length);
            return layout.closed;
        }
        if (layout.opened == null || layout.opened.length != original.length)
            layout.opened = new float[original.length];
        System.arraycopy(original, 0, layout.opened, 0, original.length);
        for (var patch : layout.patches) {
            int i = patch.offset;
            if (i < 0 || i + 10 >= original.length) continue;
            layout.opened[i + 9] = 1;
            if (patch.subtree) layout.opened[i + 10] = 1;
        }
        return layout.opened;
    }

    private static float[] fallback = new float[0];

    private static float[] closedFallback(int len) {
        if (fallback.length != len) fallback = closed(len);
        return fallback;
    }

    private static float[] closed(int len) {
        float[] arr = new float[len];
        for (int i = 0; i < len; i += STRIDE) {
            arr[i + 6] = arr[i + 7] = arr[i + 8] = 1;
            arr[i + 9] = 1;
            arr[i + 10] = 1;
        }
        return arr;
    }
}
