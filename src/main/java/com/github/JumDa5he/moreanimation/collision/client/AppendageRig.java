package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.AppendageNames;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.mojang.logging.LogUtils;
import org.joml.Vector3f;

import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;

import static com.github.JumDa5he.moreanimation.collision.HitRegion.*;
import static com.github.JumDa5he.moreanimation.collision.client.BoneHitRig.Node;

/**
 * 只在构建命中表时分析语义、父链和几何。实际射线与显隐仍走原有命中代理。
 */
final class AppendageRig {
    private static final Pattern WB = Pattern.compile("(?i)wb[0-9]*");
    private static final Pattern HEAD_BONE = Pattern.compile("(?i)(?:m?head|头部?)[0-9]*");
    private static final Pattern BODY_BONE = Pattern.compile("(?i)(?:m?(?:(?:up|down|upper|lower|all)?body|hips?|pelvis|waist)|躯干|腰|胯)[0-9]*");
    private static final Pattern FOX = Pattern.compile("(?i)(?:fox|smallfox)[0-9]*");
    private static final Pattern MASTER = Pattern.compile("(?i)(?:mtail|weiba|tails|ears|foxear)[0-9]*");
    private static final Pattern NUMBER = Pattern.compile("([0-9]+)$");
    private static final int CHAINS = 24, SEGMENTS = 32;

    private record Bone(Node node, AppendageGeometry mesh, boolean ear, boolean alternate) {
    }

    private record Axis(Vector3f start, Vector3f end, float radius) {
    }

    static void bind(BoneHitRig rig, Map<String, Node> nodes, boolean nativeModel, Function<String, AppendageGeometry> geometry) {
        var candidates = new HashMap<String, Bone>();
        var next = new HashMap<String, List<Bone>>();
        // 一条多段尾巴会多次经过同一批父骨。匹配器只属于本次绑定，不跨模型或线程共用。
        var headBone = HEAD_BONE.matcher("");
        var bodyBone = BODY_BONE.matcher("");
        var foxBone = FOX.matcher("");
        var shortTail = WB.matcher("");
        var master = MASTER.matcher("");
        for (var node : nodes.values()) {
            String name = node.name();
            if (!AppendageNames.candidate(name)) continue;
            boolean ear = !AppendageNames.valid(TAIL, name);
            var mesh = geometry.apply(name);
            if (mesh == null || !mesh.pivot.isFinite()) continue;
            boolean attached = false, fox = false;
            Node parent = nodes.get(node.parent());
            for (int depth = 0; parent != null && depth < 64; depth++, parent = nodes.get(parent.parent())) {
                String n = parent.name();
                if (n.equalsIgnoreCase("SMAllfox")) {
                    attached = false;
                    break;
                }
                if (headBone.reset(n).matches()) {
                    if (!ear) {
                        attached = false;
                        break;
                    }
                    if (!nativeModel && mesh.pivot.distanceSquared(parent.x(), parent.y(), parent.z()) > 40 * 40) break;
                    attached = true;
                }
                if (!ear && (bodyBone.reset(n).matches() ||
                        parent.parent().isEmpty() && AppendageNames.valid(TAIL, n))) attached = true;
                if (foxBone.reset(n).matches()) fox = true;
            }
            // 独立根尾在原生模型很常见。wb 仅在狐狸形态下使用，避免把腰带类缩写当成尾巴。
            if (!ear && node.parent().isEmpty()) attached = true;
            if (shortTail.reset(name).matches() && !fox) attached = false;
            if (!attached || !supplementMatches(name, node, nodes)) {
                LogUtils.getLogger().debug("忽略父链不匹配的耳尾候选骨骼 {}", name);
                continue;
            }
            if (mesh.vertices.isEmpty() && master.reset(name).matches()) continue;
            candidates.put(name, new Bone(node, mesh, ear, fox));
        }
        for (var b : candidates.values()) {
            var parent = candidates.get(b.node.parent());
            if (parent != null && b.ear == parent.ear)
                next.computeIfAbsent(b.node.parent(), k -> new ArrayList<>()).add(b);
        }
        // 共享父节点只负责分组。自然数字顺序保证同一套模型在不同客户端得到相同尾号。
        var roots = new ArrayList<Bone>();
        for (var b : candidates.values()) {
            var siblings = next.get(b.node.parent());
            var children = next.get(b.node.name());
            if (children != null && children.size() > 1) continue;
            if (siblings != null && siblings.size() == 1) continue;
            roots.add(b);
        }
        roots.sort(Comparator.comparing(Bone::alternate)
                .thenComparingInt(b -> order(b.node.name())).thenComparing(b -> b.node.name()));
        int[] counts = new int[HitRegion.values().length];
        for (var root : roots) {
            List<Bone> chain = new ArrayList<>();
            for (Bone b = root; b != null && chain.size() <= SEGMENTS; ) {
                var children = next.get(b.node.name());
                if (children != null && children.size() > 1) break;
                chain.add(b);
                b = children == null ? null : children.get(0);
            }
            if (chain.isEmpty() || chain.size() > SEGMENTS || chain.stream().allMatch(b -> b.mesh.vertices.isEmpty()))
                continue;
            HitRegion region = root.ear ? side(chain, nativeModel) : TAIL;
            if (region == null || counts[region.ordinal()] >= CHAINS) continue;
            String[] names = chain.stream().map(b -> b.node.name()).toArray(String[]::new);
            if (chain.stream().anyMatch(b -> !AppendageNames.valid(region, b.node.name()))) continue;
            int id = counts[region.ordinal()] + 1;
            boolean emitted = false;
            for (int i = 0; i < chain.size(); i++) {
                var b = chain.get(i);
                var child = i + 1 < chain.size() ? chain.get(i + 1).mesh : null;
                var axis = axis(b.mesh, child, b.ear);
                if (axis == null) {
                    LogUtils.getLogger().debug("忽略没有有效长度的耳尾节点 {}", b.node.name());
                    continue;
                }
                int n = chain.size();
                int pieces = n == 1 ? 3 : n == 2 && i == 1 ? 2 : 1;
                for (int j = 0; j < pieces; j++) {
                    int zone = n == 1 ? j : n == 2 ? i + j : Math.min(2, 3 * i / n);
                    var part = new AppendagePart(id, i, n, zone, names);
                    var start = new Vector3f(axis.start).lerp(axis.end, (float) j / pieces);
                    var end = new Vector3f(axis.start).lerp(axis.end, (j + 1f) / pieces);
                    float taper = b.ear ? (zone == 2 ? .72f : zone == 1 ? .92f : 1) : 1;
                    rig.appendage(nodes, b.node, region, part, start, end, axis.radius * taper);
                }
                emitted = true;
            }
            if (emitted) counts[region.ordinal()]++;
        }
    }

    /**
     * 头盔耳件和旧式狐狸的耳尖有特殊命名，只在已核对的结构下补充。
     */
    private static boolean supplementMatches(String name, Node n, Map<String, Node> nodes) {
        if (name.equalsIgnoreCase("LeftHEar") || name.equalsIgnoreCase("RightHEar")) {
            var parent = nodes.get(n.parent());
            return parent != null && parent.name().equals("SHEar") && parent.parent().equals("SpaceHelmet");
        }
        if (name.equals("Left_earZ") || name.equals("Right_earZ"))
            return n.parent().equals(name.substring(0, name.length() - 1));
        return true;
    }

    private static int order(String name) {
        var m = NUMBER.matcher(name);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static HitRegion side(List<Bone> chain, boolean nativeModel) {
        for (var b : chain) {
            boolean l = AppendageNames.valid(EAR_LEFT, b.node.name()), r = AppendageNames.valid(EAR_RIGHT, b.node.name());
            if (l != r) return l ? EAR_LEFT : EAR_RIGHT;
        }
        // 只有 ear、ear2 等编号时以模型横轴判侧，原生与烘焙几何的横轴相反。
        var mesh = chain.get(0).mesh;
        float x = mesh.pivot.x;
        if (Math.abs(x) < .1f && !mesh.vertices.isEmpty()) {
            for (var v : mesh.vertices) x += v.x / mesh.vertices.size();
        }
        if (Math.abs(x) < .1f) return null;
        return (nativeModel ? x : -x) > 0 ? EAR_LEFT : EAR_RIGHT;
    }

    /**
     * 中间节以实际相邻关节定轴。无后继的骨骼从顶点相对枢轴的二阶矩求长轴，方向朝向网格。
     */
    private static Axis axis(AppendageGeometry mesh, AppendageGeometry child, boolean ear) {
        var points = mesh.vertices;
        var dir = new Vector3f();
        if (child != null) dir.set(child.pivot).sub(mesh.pivot);
        float length = dir.length();
        boolean joint = length > .15f && length < (ear ? 18 : 40);
        var center = new Vector3f();
        for (var v : points) center.add(v);
        if (!points.isEmpty()) center.div(points.size());
        if (!joint) {
            if (points.isEmpty()) return null;
            dir.set(center);
            if (dir.lengthSquared() < 1.e-4f) dir.set(points.get(0));
            var tmp = new Vector3f();
            for (int i = 0; i < 6; i++) {
                tmp.zero();
                for (var v : points) tmp.fma(v.dot(dir), v);
                if (tmp.lengthSquared() < 1.e-8f) return null;
                dir.set(tmp).normalize();
            }
            if (dir.dot(center) < 0) dir.negate();
        } else dir.div(length);
        float max = -Float.MAX_VALUE, min = Float.MAX_VALUE;
        float sum = 0;
        for (var v : points) {
            float t = v.dot(dir);
            max = Math.max(max, t);
            min = Math.min(min, t);
            sum += Math.max(0, v.lengthSquared() - t * t);
        }
        // 酒狐的耳枢轴位于耳身中间，顶点均值往往偏向宽大的耳根。以绑定朝向消除主轴符号歧义。
        boolean centered = ear && !joint && min < -.30f * max && max > -.30f * min;
        if (centered && mesh.towardsTip(dir) < -.12f) {
            dir.negate();
            float end = -min;
            min = -max;
            max = end;
        }
        if (!joint) length = max;
        if (!dir.isFinite() || !(length > .15f && length < (ear ? 18 : 40))) return null;
        float radius = points.isEmpty() ? length * .22f : (float) Math.sqrt(sum / points.size()) * .63f;
        radius = Math.max(.18f, Math.min(ear ? 1.5f : 3.45f, radius));
        float start = joint ? 0 : centered ? min * .46f : Math.min(length * .4f, Math.max(-radius * .45f, min));
        return new Axis(new Vector3f(dir).mul(start), new Vector3f(dir).mul(length), radius);
    }
}
