package com.github.JumDa5he.moreanimation.compat.ysm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import com.google.gson.stream.JsonReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;

public final class YsmAnimationClip {
    private record Keyframe(YsmKeyframeExpression.Value[] pre, YsmKeyframeExpression.Value[] post, boolean catmullRom) {
        float value(YsmKeyframeExpression.Context context, boolean incoming, int axis) {
            float result = (float) (incoming ? pre : post)[axis].get(context);
            if (!Float.isFinite(result)) throw new IllegalArgumentException("关键帧求值结果无效");
            return result;
        }
    }

    /**
     * 解析阶段排好时间，逐帧查找无需装箱，也不为插值两端创建临时数组。
     */
    public static final class Channel {
        private final String bone;
        private final int offset;
        private final double[] times;
        private final Keyframe[] frames;

        public Channel(String bone, int offset, NavigableMap<Double, Keyframe> keys) {
            this.bone = bone;
            this.offset = offset;
            times = new double[keys.size()];
            frames = new Keyframe[keys.size()];
            int index = 0;
            for (var entry : keys.entrySet()) {
                times[index] = entry.getKey();
                frames[index++] = entry.getValue();
            }
        }

        public String bone() {
            return bone;
        }

        float initialValue(YsmKeyframeExpression.Context context, int axis) {
            return frames[0].value(context, false, axis);
        }

        public int offset() {
            return offset;
        }

        /**
         * 保留原来的查询接口，调用方无法改写正在播放的关键帧。
         */
        public NavigableMap<Double, Keyframe> keys() {
            var copy = new TreeMap<Double, Keyframe>();
            for (int i = 0; i < times.length; i++) copy.put(times[i], frames[i]);
            return Collections.unmodifiableNavigableMap(copy);
        }

        public float[] sample(double seconds) {
            return sample(seconds, 20, 20);
        }

        /** 玩家轨道只需要三个分量，复用本次牵手的临时数组。 */
        public void sampleInto(double seconds, float[] output) {
            sampleInto(new YsmKeyframeExpression.Context(seconds, 20, 20), output, 0);
        }

        public float[] sample(double seconds, double health, double maxHealth) {
            float[] result = new float[3];
            sampleInto(new YsmKeyframeExpression.Context(seconds, health, maxHealth), result, 0);
            return result;
        }

        void sampleInto(YsmKeyframeExpression.Context context, float[] output, int start) {
            double time = context.animationTime();
            int hit = Arrays.binarySearch(times, time);
            int right = -hit - 1;
            if (hit >= 0 || right == 0 || right == times.length) {
                int index = hit >= 0 ? hit : right == 0 ? 0 : times.length - 1;
                for (int axis = 0; axis < 3; axis++) {
                    output[start + axis] = frames[index].value(context, hit < 0 && right == 0, axis);
                }
                return;
            }
            int left = right - 1;
            double fraction = (time - times[left]) / (times[right] - times[left]);
            boolean curved = frames[left].catmullRom || frames[right].catmullRom;
            for (int axis = 0; axis < 3; axis++) {
                // 在两个关键帧之间，从左帧的 post 插值到右帧的 pre，到达右帧再切换。
                float a = frames[left].value(context, false, axis);
                float b = frames[right].value(context, true, axis);
                float value;
                if (curved) {
                    float before = left == 0 ? a : frames[left - 1].value(context, false, axis);
                    float after = right + 1 == times.length ? b : frames[right + 1].value(context, true, axis);
                    value = catmullRom(before, a, b, after, fraction);
                } else {
                    value = (float) (a + fraction * (b - a));
                }
                if (!Float.isFinite(value)) throw new IllegalArgumentException("插值结果无效");
                output[start + axis] = value;
            }
        }

        private static float catmullRom(float before, float a, float b, float after, double t) {
            double t2 = t * t;
            double t3 = t2 * t;
            return (float) (0.5 * (2 * a + (-before + b) * t
                    + (2 * before - 5 * a + 4 * b - after) * t2
                    + (-before + 3 * a - 3 * b + after) * t3));
        }
    }

    public final double length;
    public final boolean loop;
    public final List<Channel> channels;
    public final Set<String> omittedFeatures;

    private YsmAnimationClip(double length, boolean loop, List<Channel> channels, Set<String> omittedFeatures) {
        this.length = length;
        this.loop = loop;
        this.channels = List.copyOf(channels);
        this.omittedFeatures = Set.copyOf(omittedFeatures);
    }

    public static Map<String, YsmAnimationClip> read(Reader reader, Set<String> actions) {
        return read(reader, actions, (action, error) -> {
            throw error;
        });
    }

    public static Map<String, YsmAnimationClip> read(Reader reader, Set<String> actions,
                                                     BiConsumer<String, RuntimeException> onError) {
        JsonObject animations = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
        Map<String, YsmAnimationClip> clips = new LinkedHashMap<>();
        for (String action : actions) {
            try {
                JsonObject clip = animations.getAsJsonObject(action);
                if (clip == null) throw new IllegalArgumentException("Missing animation: " + action);
                clips.put(action, parse(action, clip));
            } catch (RuntimeException error) {
                onError.accept(action, error);
            }
        }
        return Map.copyOf(clips);
    }

    /** 逐个解析请求的片段，跳过不需要的关键帧，避免同时保留整份主文件的语法树。 */
    static Map<String, YsmAnimationClip> readSelected(Reader reader, Set<String> actions,
                                                      BiConsumer<String, RuntimeException> onError) throws IOException {
        var in = new JsonReader(reader);
        in.setLenient(true);
        Map<String, YsmAnimationClip> result = new LinkedHashMap<>();
        in.beginObject();
        while (in.hasNext()) {
            if (!"animations".equals(in.nextName())) {
                in.skipValue();
                continue;
            }
            in.beginObject();
            while (in.hasNext()) {
                String id = in.nextName();
                if (!actions.contains(id)) {
                    in.skipValue();
                    continue;
                }
                var json = JsonParser.parseReader(in);
                try {
                    result.put(id, parse(id, json.getAsJsonObject()));
                } catch (RuntimeException error) {
                    onError.accept(id, error);
                }
            }
            in.endObject();
        }
        in.endObject();
        return Map.copyOf(result);
    }

    private static YsmAnimationClip parse(String action, JsonObject clip) {
        Set<String> omittedFeatures = new LinkedHashSet<>();
        for (String key : clip.keySet()) {
            if ("timeline".equals(key)) {
                omittedFeatures.add(key);
            } else if (!Set.of("loop", "animation_length", "bones").contains(key)) {
                throw new IllegalArgumentException("Unsupported " + action + " property: " + key);
            }
        }
        double declaredLength = clip.has("animation_length")
                ? clip.get("animation_length").getAsDouble() : Double.NaN;
        if (clip.has("animation_length") && (!Double.isFinite(declaredLength) || declaredLength <= 0)) {
            throw new IllegalArgumentException("Invalid " + action + " clip length");
        }
        boolean loop = false;
        if (clip.has("loop")) {
            JsonElement loopValue = clip.get("loop");
            if (!loopValue.isJsonPrimitive()) throw new IllegalArgumentException("Invalid loop mode in " + action);
            if (loopValue.getAsJsonPrimitive().isBoolean()) {
                loop = loopValue.getAsBoolean();
            } else if (!"hold_on_last_frame".equals(loopValue.getAsString())) {
                throw new IllegalArgumentException("Unsupported loop mode in " + action + ": " + loopValue);
            }
        }
        List<Channel> channels = new ArrayList<>();
        double maxFrameTime = 0;
        for (var bone : clip.getAsJsonObject("bones").entrySet()) {
            for (var entry : bone.getValue().getAsJsonObject().entrySet()) {
                int offset = switch (entry.getKey()) {
                    case "rotation" -> 0;
                    case "position" -> 3;
                    case "scale" -> 6;
                    default -> throw new IllegalArgumentException(
                            "Unsupported " + action + " channel: " + entry.getKey());
                };
                NavigableMap<Double, Keyframe> keys = new TreeMap<>();
                if (entry.getValue().isJsonObject()) {
                    for (var frame : entry.getValue().getAsJsonObject().entrySet()) {
                        double time = Double.parseDouble(frame.getKey());
                        if (!Double.isFinite(time) || time < 0
                                || Double.isFinite(declaredLength) && time > declaredLength) {
                            throw new IllegalArgumentException("Invalid " + action + " frame time");
                        }
                        maxFrameTime = Math.max(maxFrameTime, time);
                        keys.put(time, keyframe(action, frame.getValue()));
                    }
                } else {
                    keys.put(0.0, keyframe(action, entry.getValue()));
                }
                if (keys.isEmpty()) throw new IllegalArgumentException("Empty " + action + " channel");
                channels.add(new Channel(bone.getKey(), offset, keys));
            }
        }
        double length = Double.isFinite(declaredLength) ? declaredLength : Math.max(1.0, maxFrameTime);
        return new YsmAnimationClip(length, loop, channels, omittedFeatures);
    }

    public double time(double seconds) {
        return loop ? Math.max(0, seconds) % length : Math.min(length, Math.max(0, seconds));
    }

    private static Keyframe keyframe(String action, JsonElement element) {
        if (!element.isJsonObject()) {
            var value = vector(action, element);
            return new Keyframe(value, value, false);
        }
        JsonObject object = element.getAsJsonObject();
        if (!object.has("pre") && !object.has("post"))
            throw new IllegalArgumentException("Missing keyframe value in " + action);
        String interpolation = object.has("lerp_mode") ? object.get("lerp_mode").getAsString() : "linear";
        if (!"linear".equals(interpolation) && !"catmullrom".equals(interpolation))
            throw new IllegalArgumentException("Unsupported interpolation in " + action + ": " + interpolation);
        for (String key : object.keySet()) {
            if (!Set.of("pre", "post", "lerp_mode").contains(key)) {
                throw new IllegalArgumentException("Unsupported complex keyframe property in " + action + ": " + key);
            }
        }
        var pre = vector(action, object.has("pre") ? object.get("pre") : object.get("post"));
        var post = object.has("post") ? vector(action, object.get("post")) : pre;
        return new Keyframe(pre, post, "catmullrom".equals(interpolation));
    }

    private static YsmKeyframeExpression.Value[] vector(String action, JsonElement element) {
        if (element.isJsonPrimitive()) {
            var scalar = value(action, element);
            return new YsmKeyframeExpression.Value[]{scalar, scalar, scalar};
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() != 3) throw new IllegalArgumentException("Expected XYZ vector in " + action);
        return new YsmKeyframeExpression.Value[]{value(action, array.get(0)),
                value(action, array.get(1)), value(action, array.get(2))};
    }

    private static YsmKeyframeExpression.Value value(String action, JsonElement element) {
        if (!element.isJsonPrimitive()) throw new IllegalArgumentException("Complex keyframe in " + action);
        var primitive = element.getAsJsonPrimitive();
        if (primitive.isNumber()) {
            float constant = primitive.getAsFloat();
            if (!Float.isFinite(constant)) throw new IllegalArgumentException("Non-finite keyframe in " + action);
            return context -> constant;
        }
        if (primitive.isString()) return YsmKeyframeExpression.compile(primitive.getAsString());
        throw new IllegalArgumentException("Invalid keyframe in " + action);
    }
}
