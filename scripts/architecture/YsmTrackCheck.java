package com.github.JumDa5he.moreanimation.compat.ysm;

import java.io.StringReader;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class YsmTrackCheck {
    public static void main(String[] args) throws Exception {
        var root = Path.of(System.getProperty("moreanimation.project"), "src/main/resources");
        checkSelected(root.resolve("tlm_custom_pack/touhou_little_maid-1.0.0/assets/mypack/animation/unknown.animation.json"),
                Set.of("afraid", "sosad", "dizziness"));
        checkSelected(root.resolve("assets/moreanimation/animation/hold_hand.animation.json"),
                Set.of("hand_hold_front_start", "hand_hold_front_hold", "hand_hold_front_end", "hand_hold_rejected"));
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
        checkRestore();
        System.out.println("通过缺骨、动态遮罩、嵌套重入、异常后恢复、分量逆序还原");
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
