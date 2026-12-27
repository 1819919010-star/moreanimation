package com.github.JumDa5he.moreanimation.hand.client;

import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.Reader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 只读取手模型使用的自由网格、局部关节和线性关键帧。加载后不再查找骨名或解析文本。 */
final class HandRig {
    private record Key(float time, Vector3f value) {}

    private record Curve(Key[] frames) {
        static Curve read(JsonObject track, String channel) {
            var keys = new ArrayList<Key>();
            for (var raw : track.getAsJsonArray("keyframes")) {
                var key = raw.getAsJsonObject();
                if (!channel.equals(key.get("channel").getAsString())) continue;
                if (!"linear".equals(key.get("interpolation").getAsString()))
                    throw new IllegalArgumentException("手部动作含非线性关键帧");
                var p = key.getAsJsonArray("data_points").get(0).getAsJsonObject();
                keys.add(new Key(key.get("time").getAsFloat(),
                        new Vector3f(p.get("x").getAsFloat(), p.get("y").getAsFloat(), p.get("z").getAsFloat())));
            }
            keys.sort(Comparator.comparingDouble(Key::time));
            return new Curve(keys.toArray(Key[]::new));
        }

        Vector3f at(float t, Vector3f result) {
            if (frames.length == 0) return result.zero();
            Key previous = frames[0];
            if (t <= previous.time) return result.set(previous.value);
            for (int i = 1; i < frames.length; i++) {
                Key next = frames[i];
                if (t < next.time) return previous.value.lerp(next.value,
                        (t - previous.time) / (next.time - previous.time), result);
                previous = next;
            }
            return result.set(previous.value);
        }
    }

    private record Clip(float length, Curve position, Curve[] rotations) {}
    record Joint(String name, String id, int parent, Vector3f offset, Vector3f rotation, float[] vertices) {}
    // 每个面依次存储法线和四组位置、纹理坐标。三角面复用最后一个顶点。
    static final int FACE_SIZE = 3 + 4 * 5;
    final Joint[] joints;
    final Matrix4f[] matrices;
    final int forearm;
    private final EnumMap<HandMotion, Clip> clips = new EnumMap<>(HandMotion.class);
    private HandMotion lastMotion;
    private float lastTime, lastWeight;
    private final Vector3f angles = new Vector3f(), shift = new Vector3f(), rest = new Vector3f();

    HandRig(Reader reader) {
        var data = JsonParser.parseReader(reader).getAsJsonObject();
        var size = data.getAsJsonObject("resolution");
        var parts = new ArrayList<Joint>();
        var groups = index(data.getAsJsonArray("groups"), "uuid");
        var elements = index(data.getAsJsonArray("elements"), "uuid");
        var root = data.getAsJsonArray("outliner").get(0).getAsJsonObject();
        readJoint(root, -1, new Vector3f(), groups, elements, parts, size.get("width").getAsFloat(),
                size.get("height").getAsFloat());
        joints = parts.toArray(Joint[]::new);
        matrices = new Matrix4f[joints.length];
        int arm = -1;
        for (int i = 0; i < joints.length; i++) {
            matrices[i] = new Matrix4f();
            if (joints[i].name.equals("forearm")) arm = i;
        }
        if (arm < 0 || !joints[0].name.equals("hand_root")) throw new IllegalArgumentException("手模型缺少前臂或根骨");
        forearm = arm;
        var animations = index(data.getAsJsonArray("animations"), "name");
        for (var motion : HandMotion.values()) {
            if (motion == HandMotion.IDLE) continue;
            var raw = animations.get(motion.clip);
            var tracks = raw.getAsJsonObject("animators");
            Curve[] rotations = new Curve[joints.length];
            for (int i = 0; i < joints.length; i++)
                rotations[i] = Curve.read(tracks.getAsJsonObject(joints[i].id), "rotation");
            clips.put(motion, new Clip(raw.get("length").getAsFloat(),
                    Curve.read(tracks.getAsJsonObject(joints[0].id), "position"), rotations));
        }
    }

    private static Map<String, JsonObject> index(JsonArray array, String key) {
        Map<String, JsonObject> map = new HashMap<>();
        for (var value : array) {
            JsonObject item = value.getAsJsonObject();
            map.put(item.get(key).getAsString(), item);
        }
        return map;
    }

    private static Vector3f vector(JsonArray v) {
        return new Vector3f(v.get(0).getAsFloat(), v.get(1).getAsFloat(), v.get(2).getAsFloat());
    }

    private static void readJoint(JsonObject node, int parent, Vector3f parentOrigin,
                                  Map<String, JsonObject> groups, Map<String, JsonObject> elements,
                                  List<Joint> parts, float width, float height) {
        String id = node.get("uuid").getAsString();
        var group = groups.get(id);
        var origin = vector(group.getAsJsonArray("origin"));
        var children = node.getAsJsonArray("children");
        int count = 0;
        for (var child : children) {
            if (child.isJsonPrimitive()) count += elements.get(child.getAsString()).getAsJsonObject("faces").size();
        }
        float[] vertices = new float[count * FACE_SIZE];
        int pos = 0;
        for (var child : children) {
            if (!child.isJsonPrimitive()) continue;
            var mesh = elements.get(child.getAsString());
            var offset = vector(mesh.getAsJsonArray("origin")).sub(origin);
            var raw = mesh.getAsJsonObject("vertices");
            for (var entry : mesh.getAsJsonObject("faces").entrySet()) {
                var face = entry.getValue().getAsJsonObject();
                var order = face.getAsJsonArray("vertices");
                if (order.size() < 3 || order.size() > 4) throw new IllegalArgumentException("手模型面数错误");
                var uv = face.getAsJsonObject("uv");
                var points = new Vector3f[4];
                int start = pos;
                pos += 3;
                for (int corner = 0; corner < 4; corner++) {
                    String key = order.get(Math.min(corner, order.size() - 1)).getAsString();
                    var p = points[corner] = vector(raw.getAsJsonArray(key)).add(offset);
                    vertices[pos++] = p.x;
                    vertices[pos++] = p.y;
                    vertices[pos++] = p.z;
                    vertices[pos++] = uv.getAsJsonArray(key).get(0).getAsFloat() / width;
                    vertices[pos++] = uv.getAsJsonArray(key).get(1).getAsFloat() / height;
                }
                var n = points[1].sub(points[0]).cross(points[2].sub(points[0])).normalize();
                if (!n.isFinite()) throw new IllegalArgumentException("手部网格含退化面");
                vertices[start] = n.x;
                vertices[start + 1] = n.y;
                vertices[start + 2] = n.z;
            }
        }
        int current = parts.size();
        parts.add(new Joint(group.get("name").getAsString(), id, parent, new Vector3f(origin).sub(parentOrigin),
                vector(group.getAsJsonArray("rotation")), vertices));
        for (var child : children) {
            if (child.isJsonObject()) readJoint(child.getAsJsonObject(), current, origin, groups, elements, parts, width, height);
        }
    }

    record Bounds(float left, float right, float bottom, float top) {
        Bounds union(Bounds other) {
            return new Bounds(Math.min(left, other.left), Math.max(right, other.right),
                    Math.min(bottom, other.bottom), Math.max(top, other.top));
        }
    }

    private final EnumMap<HandMotion, Bounds> previews = new EnumMap<>(HandMotion.class);

    /** 单次收势片段取动作中段，忽略前臂，按真实网格边界缩放轮盘缩略图。 */
    Bounds preview(HandMotion motion) {
        sample(motion, motion.preview > 0 ? motion.preview : length(motion), 1);
        var cached = previews.get(motion);
        if (cached != null) return cached;
        var min = new Vector3f(Float.POSITIVE_INFINITY);
        var max = new Vector3f(Float.NEGATIVE_INFINITY);
        var point = new Vector3f();
        for (int i = 0; i < joints.length; i++) {
            if (i == forearm) continue;
            var data = joints[i].vertices;
            for (int at = 0; at < data.length; at += FACE_SIZE) {
                for (int v = at + 3; v < at + FACE_SIZE; v += 5) {
                    matrices[i].transformPosition(data[v], data[v + 1], data[v + 2], point);
                    min.min(point);
                    max.max(point);
                }
            }
        }
        var result = new Bounds(min.x, max.x, min.y, max.y);
        previews.put(motion, result);
        return result;
    }

    float length(HandMotion motion) {
        return clips.get(motion).length;
    }

    /** 仅在渲染线程采样。用手指自然放松的起手帧作待机姿势，每个关节按原模型的局部轴旋转。 */
    void sample(HandMotion motion, float seconds, float weight) {
        Clip idle = clips.get(HandMotion.MIDDLE);
        Clip clip = motion == HandMotion.IDLE ? idle : clips.get(motion);
        if (motion == HandMotion.IDLE) seconds = 0;
        if (motion == HandMotion.PAT) seconds %= clip.length;
        else seconds = Math.min(seconds, clip.length);
        // 腕点求解和绘制共用同一次采样，保持在末帧时也不用重新插值。
        if (motion == lastMotion && seconds == lastTime && weight == lastWeight) return;
        clip.position.at(seconds, shift);
        if (weight < 1) idle.position.at(0, rest).lerp(shift, weight, shift);
        for (int i = 0; i < joints.length; i++) {
            Joint joint = joints[i];
            clip.rotations[i].at(seconds, angles);
            if (weight < 1) {
                idle.rotations[i].at(0, rest);
                for (int axis = 0; axis < 3; axis++) {
                    float base = rest.get(axis);
                    angles.setComponent(axis, base + Mth.wrapDegrees(angles.get(axis) - base) * weight);
                }
            }
            angles.add(joint.rotation).mul(Mth.DEG_TO_RAD);
            Matrix4f matrix = matrices[i];
            if (joint.parent < 0) matrix.translation(shift);
            else matrix.set(matrices[joint.parent]);
            matrix.translate(joint.offset).rotateZYX(angles.z, angles.y, angles.x);
        }
        lastMotion = motion;
        lastTime = seconds;
        lastWeight = weight;
    }
}
