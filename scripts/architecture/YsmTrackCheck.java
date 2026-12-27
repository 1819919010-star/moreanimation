package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import it.unimi.dsi.fastutil.ints.Int2ReferenceOpenHashMap;

import java.io.StringReader;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class YsmTrackCheck {
    private static void checkRevision() {
        var map = new Int2ReferenceOpenHashMap<Object>();
        var first = new Object();
        var last = new String("同名骨");
        map.put(0, first);
        map.put(2457, last);
        map.put(-17, new Object());
        var revision = new YsmSkeleton.Revision(map);
        if (!revision.matches(map)) throw new AssertionError("同一份骨架意外失效");
        map.put(2457, new String("同名骨"));
        if (revision.matches(map)) throw new AssertionError("单根骨替换后仍在复用旧骨架");
        map.put(2457, last);
        map.remove(-17);
        if (revision.matches(map)) throw new AssertionError("骨数变化后仍在复用旧骨架");
        map.put(303, first);
        if (revision.matches(map)) throw new AssertionError("同数量换键后仍在复用旧骨架");
    }

    public static void main(String[] args) throws Exception {
        checkRevision();
        // 普通骨架保留片段的原始高度，小体型限制下沉，缺少髋部时仍能播放。
        check(TailStepTracks.height("tail_step", -14.07f, 18.95f) == -14.07f);
        check(TailStepTracks.height("step2", -14.07f, 8) == -6);
        for (String phase : new String[]{"tail_step_tug", "tail_step_break"}) {
            check(Math.abs(TailStepTracks.height(phase, -14.07f, 8) + 6) < .0001);
            check(TailStepTracks.height(phase, -13f, 8) > -6);
            check(TailStepTracks.height(phase, -9.26f, 18.95f) == -9.26f);
        }
        check(TailStepTracks.height("tail_peek", -16.18f, 18.95f) == -16.18f);
        check(TailStepTracks.height("tail_drum", -16.18f, 10) > -10);
        check(TailStepTracks.height("tail_tickle", -14.07f, Float.NaN) == -14.07f);
        var root = Path.of(System.getProperty("moreanimation.project"), "src/main/resources");
        int total = 0;
        for (var source : ActionCatalog.Source.values()) {
            var ids = new HashSet<String>();
            for (var clip : ActionCatalog.CLIPS.values()) {
                if (clip.source() == source && (source == ActionCatalog.Source.PLAYER
                        || clip.traits().contains(ActionCatalog.Trait.YSM_BODY)
                        || clip.traits().contains(ActionCatalog.Trait.YSM_FACE))) ids.add(clip.id());
            }
            if (ids.isEmpty()) continue;
            var folder = source == ActionCatalog.Source.MAIN
                    ? root.resolve("tlm_custom_pack/touhou_little_maid-1.0.0/assets/mypack/animation")
                    : root.resolve("assets/moreanimation/animation");
            checkSelected(folder.resolve(source.file), ids);
            total += ids.size();
        }
        String source = """
                {"animations":{"demo":{"animation_length":2,"bones":{
                  "Ear":{"rotation":["q.health","q.anim_time",3],"position":["1 / q.health",0,1]},
                  "Absent":{"scale":["1 / 0",0,0]}
                }}}}
                """;
        var clip = YsmAnimationClip.read(new StringReader(source), Set.of("demo")).get("demo");
        Object reference = new Object();
        var bindings = new YsmTrackBindings(Map.of(), Map.of("ear", reference));
        var missing = new HashSet<String>();
        var first = new YsmKeyframeExpression.Context(.25, 0, 20);
        var second = new YsmKeyframeExpression.Context(.5, 4, 20);
        try (var outer = bindings.sample(clip, first, name -> 2, missing)) {
            check(outer.size() == 1 && outer.track(0).bone() == reference && outer.value(0, 0) == 0);
            check(missing.equals(Set.of("Absent")));
            try (var inner = bindings.sample(clip, second, null, null)) {
                check(inner.size() == 2 && inner.value(0, 0) == 4 && inner.value(1, 0) == .25f);
            }
            check(outer.value(0, 1) == .25f && outer.size() == 1);
        }
        try (var ignored = bindings.sample(clip, first, null, null)) {
            throw new AssertionError("无效数值穿透到写入阶段");
        } catch (IllegalArgumentException expected) {
            try (var next = bindings.sample(clip, second, null, null)) {
                check(next.size() == 2 && next.value(0, 1) == .5f);
            }
        }
        checkRootBinding();
        checkRestore();
        System.out.println("通过根骨别名优先级、" + total + " 个流式片段对照、缺骨、动态遮罩、嵌套重入、异常后恢复、分量逆序还原");
    }

    private static void checkSelected(Path file, Set<String> names) throws Exception {
        String data = Files.readString(file);
        var original = YsmAnimationClip.read(new StringReader(data), names);
        var selected = YsmAnimationClip.readSelected(new StringReader(data), names,
                (id, error) -> { throw new AssertionError(id, error); });
        check(selected.keySet().equals(names));
        for (String id : names) {
            var a = original.get(id);
            var b = selected.get(id);
            check(a.length == b.length && a.loop == b.loop && a.omittedFeatures.equals(b.omittedFeatures));
            check(a.channels.size() == b.channels.size());
            for (int i = 0; i < a.channels.size(); i++) {
                var x = a.channels.get(i);
                var y = b.channels.get(i);
                check(x.bone().equals(y.bone()) && x.offset() == y.offset() && x.keys().keySet().equals(y.keys().keySet()));
                for (int step = 0; step <= 40; step++) {
                    double time = a.length * step / 40;
                    check(Arrays.equals(x.sample(time, 7, 20), y.sample(time, 7, 20)));
                }
            }
        }
    }

    private static void checkRootBinding() throws Exception {
        Object body = new Object();
        Object root = new Object();
        var time = new YsmKeyframeExpression.Context(0, 20, 20);
        var single = new YsmTrackBindings(Map.of("MAllBody", body), Map.of("mallbody", body));
        var both = new YsmTrackBindings(Map.of("MAllBody", body, "MRoot", root),
                Map.of("mallbody", body, "mroot", root));
        check(single.rootAlias("MAllBody") && !both.rootAlias("MAllBody"));
        String alias = "\"MRoot\":{\"rotation\":[0,0,0],\"position\":[4,5,6]}";
        String direct = "\"MAllbody\":{\"rotation\":[12,23,34]}";
        for (String bones : new String[]{alias + "," + direct, direct + "," + alias}) {
            String json = "{\"animations\":{\"demo\":{\"animation_length\":1,\"bones\":{" + bones + "}}}}";
            var clip = YsmAnimationClip.read(new StringReader(json), Set.of("demo")).get("demo");
            try (var result = single.sample(clip, time, null, null)) {
                check(result.size() == 2);
                int rot = result.track(0).channel().offset() == 0 ? 0 : 1;
                check(result.track(rot).bone() == body && result.value(rot, 0) == 12);
                check(result.track(1 - rot).channel().offset() == 3 && result.value(1 - rot, 0) == 4);
            }
            try (var result = single.sample(clip, time, name -> name.equalsIgnoreCase("MAllBody") ? 1 : 0, null)) {
                check(result.size() == 1 && result.track(0).channel().offset() == 3);
            }
            try (var result = both.sample(clip, time, null, null)) {
                check(result.size() == 3);
                for (int i = 0; i < result.size(); i++) {
                    var track = result.track(i);
                    check(track.bone() == (track.channel().bone().equals("MRoot") ? root : body));
                }
            }
        }
    }

    private static void checkRestore() throws Exception {
        var undo = new YsmPoseBuffer();
        var claim = new YsmPoseBuffer();
        var a = new Bone();
        var b = new Bone();
        var read = new Method[]{Bone.class.getMethod("read")};
        var write = new Method[]{Bone.class.getMethod("write", float.class)};
        for (int i = 0; i < 650; i++) {
            undo.add(a, 0, a.read());
            a.write(i);
        }
        b.write(7);
        claim.add(a, 0, 1);
        claim.add(b, 0, 2);
        var channels = new YsmChannels(read, write);
        claim.reapply(channels, undo);
        check(a.read() == 1 && b.read() == 2);
        undo.restore(channels, failure -> { throw new AssertionError(failure); });
        check(a.read() == -1 && b.read() == 7 && undo.size() == 0);
    }

    public static final class Bone {
        private float value = -1;

        public float read() {
            return value;
        }

        public void write(float value) {
            this.value = value;
        }
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("姿态隔离检查失败");
    }
}
