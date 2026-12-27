package com.github.JumDa5he.moreanimation.compat.ysm;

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
    private final Map<YsmAnimationClip, Binding> clips = new LinkedHashMap<>(8, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<YsmAnimationClip, Binding> eldest) {
            return size() > CLIP_LIMIT;
        }
    };

    YsmTrackBindings(Map<String, Object> named, Map<String, Object> normalized) {
        this.named = named;
        this.normalized = normalized;
    }

    Object bone(String name) {
        Object bone = named.get(name);
        return bone != null ? bone : normalized.get(name.toLowerCase(Locale.ROOT));
    }

    private Binding bind(YsmAnimationClip clip) {
        var tracks = new Track[clip.channels.size()];
        for (int i = 0; i < tracks.length; i++) {
            var channel = clip.channels.get(i);
            String key = channel.bone().toLowerCase(Locale.ROOT);
            Object bone = bone(channel.bone());
            tracks[i] = new Track(channel, bone, 1 << (channel.offset() / 3), ROOTS.contains(key));
        }
        return new Binding(tracks);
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
