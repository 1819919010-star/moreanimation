package com.github.JumDa5he.moreanimation.compat.ysm;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * 缓存当前骨架的片段绑定。只缓存骨骼身份，不缓存血量、时间和本帧的通道归属。
 */
final class YsmTrackBindings {
    private static final int CLIP_LIMIT = 12;
    private static final Set<String> ROOTS = Set.of("root", "mroot", "mallbody", "allbody");
    private final Map<String, Object> named;
    private final Map<String, Object> normalized;
    private final Object rootAlias;
    private float hipHeight = Float.NaN;

    // 只在需要按髋高适配的片段中解析一次。换骨架或重载时绑定表随之重建。
    float hipHeight(YsmAccess access) throws ReflectiveOperationException {
        if (!Float.isNaN(hipHeight)) return hipHeight;
        var leg = normalized.get("rightleg");
        if (leg == null) leg = normalized.get("leftleg");
        if (access.locate.getDeclaringClass().isInstance(leg)
                && access.locate.invoke(leg) instanceof com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone bone) {
            return hipHeight = bone.getPivotY();
        }
        return hipHeight = 0;
    }

    // YSM 在原生坐姿之上叠加片段，Root 与 MRoot 的位移必须相加。
    // 酒狐通常用 AllBody2 反向补偿坐高，迷你骨架只有 PlaneRoot，坐下时模型按 0.7 倍缩放下移半格。
    float seatedHeight(YsmAccess access) throws ReflectiveOperationException {
        Object root = normalized.get("root");
        if (root == null) return 0;
        Object parent = normalized.get("mroot");
        Object body = normalized.get("allbody2");
        float compensation = body == null
                ? (normalized.containsKey("planeroot") ? 8 / .7f : 0)
                : access.read(body, 4);
        return access.read(root, 4) + (parent == null ? 0 : access.read(parent, 4)) - compensation;
    }

    private final Map<YsmAnimationClip, Binding> clips = new LinkedHashMap<>(8, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<YsmAnimationClip, Binding> eldest) {
            return size() > CLIP_LIMIT;
        }
    };

    YsmTrackBindings(Map<String, Object> named, Map<String, Object> normalized) {
        this.named = named;
        this.normalized = normalized;
        // 把兼容别名和真实名称分开，不能由 JSON 书写顺序决定同一骨骼的姿态。
        rootAlias = normalized.containsKey("mroot") ? null : normalized.get("mallbody");
    }

    Object normalized(String key) {
        return normalized.get(key);
    }

    boolean rootAlias(String name) {
        return rootAlias != null && named.get(name) == rootAlias;
    }

    Object bone(String name) {
        Object bone = named.get(name);
        return bone != null ? bone : normalized.get(name.toLowerCase(Locale.ROOT));
    }

    private Binding bind(YsmAnimationClip clip) {
        var tracks = new ArrayList<Track>(clip.channels.size());
        var selected = new IdentityHashMap<Object, int[]>();
        for (var channel : clip.channels) {
            String key = channel.bone().toLowerCase(Locale.ROOT);
            Object bone = bone(channel.bone());
            if (bone == null && "mroot".equals(key)) bone = rootAlias;
            int component = channel.offset() / 3;
            var track = new Track(channel, bone, 1 << component, ROOTS.contains(key));
            if (bone != null) {
                // 每根真实骨骼的旋转、位置、缩放分别选轨。缺失的分量仍可由别名补上。
                var slots = selected.computeIfAbsent(bone, ignored -> new int[]{-1, -1, -1});
                int prior = slots[component];
                if (prior >= 0) {
                    if (priority(track) > priority(tracks.get(prior))) tracks.set(prior, track);
                    continue;
                }
                slots[component] = tracks.size();
            }
            tracks.add(track);
        }
        return new Binding(tracks.toArray(Track[]::new));
    }

    private int priority(Track track) {
        String name = track.channel.bone();
        if (named.get(name) == track.bone) return 2;
        return normalized.get(name.toLowerCase(Locale.ROOT)) == track.bone ? 1 : 0;
    }

    record Track(YsmAnimationClip.Channel channel, Object bone, int mask, boolean root) {
    }

    private record Binding(Track[] tracks, Frame scratch) {
        Binding(Track[] tracks) {
            this(tracks, new Frame(tracks.length));
        }
    }

    /**
     * 先确定本帧能写入的轨道，再做完整求值。任一表达式失败都不会留下半套姿态。
     */
    Frame sample(YsmAnimationClip clip, YsmKeyframeExpression.Context context, ToIntFunction<String> blocked,
                 Set<String> missing) {
        var binding = clips.computeIfAbsent(clip, this::bind);
        // 多层或递归渲染可能暂时使用同一副骨架，内层只能写自己的缓冲区。
        Frame frame = binding.scratch.inUse ? new Frame(binding.tracks.length) : binding.scratch;
        frame.inUse = true;
        try {
            String last = null;
            int mask = 0;
            for (Track track : binding.tracks) {
                String name = track.channel.bone();
                if (blocked != null && !name.equals(last)) {
                    last = name;
                    mask = blocked.applyAsInt(name);
                }
                if ((mask & track.mask) != 0) continue;
                if (track.bone == null) {
                    if (missing != null) missing.add(name);
                    continue;
                }
                track.channel.sampleInto(context, frame.values, frame.count * 3);
                frame.active[frame.count++] = track;
            }
            return frame;
        } catch (RuntimeException | Error failure) {
            frame.close();
            throw failure;
        }
    }

    static final class Frame implements AutoCloseable {
        private final Track[] active;
        private final float[] values;
        private boolean inUse;
        private int count;

        private Frame(int capacity) {
            active = new Track[capacity];
            values = new float[capacity * 3];
        }

        int size() {
            return count;
        }

        Track track(int index) {
            return active[index];
        }

        float value(int index, int axis) {
            return values[index * 3 + axis];
        }

        @Override
        public void close() {
            count = 0;
            inUse = false;
        }
    }
}
