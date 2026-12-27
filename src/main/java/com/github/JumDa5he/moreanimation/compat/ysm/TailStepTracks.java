package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.GeckoForm;
import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.client.TailStepClient;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import org.joml.Vector3f;

import java.util.Map;

/** 原文件按单尾制作。九尾模型按命中骨查到所属尾链，只让该链受压，其余尾巴保留各自的展开角。 */
public final class TailStepTracks {
    /** 坐姿片段按髋高保留折腿空间。只限制过深的下沉，缺骨或枢轴异常时沿用原片。 */
    public static float height(String action, float y, float hip) {
        if (!(hip > 0) || !Float.isFinite(hip) || y >= 0) return y;
        // 小骨架也要保留起伏，直接截断每一帧会把整段拉扯压成静止坐姿。
        if ("tail_step_tug".equals(action) || "tail_step_break".equals(action)) {
            return y * Math.min(1, hip * .75f / 14.07f);
        }
        float limit = "tail_peek".equals(action) || "tail_drum".equals(action) ? .86f : .75f;
        return Math.max(y, -hip * limit);
    }

    @FunctionalInterface
    public interface Writer<E extends Exception> {
        void put(String bone, int component, float x, float y, float z) throws E;
    }

    public static <E extends Exception> void apply(EntityMaid maid, TailGroups.Layout layout, float partial,
                                                    Writer<E> writer) throws E {
        String hit = TailStepClient.selected(maid);
        int base = TailGroups.stepBase(layout, hit);
        if (base == 0) return;
        String id = MaidAnimationData.activeAction(maid);
        if (!ActionCatalog.has(id, ActionCatalog.Trait.TAIL_STEP)) return;
        var clip = YsmClipLibrary.get(id);
        if (clip == null) return;
        // 只在踩实受击的瞬间阻止受击动画把压痕抽离脚底，平时保留未打帧尾节的自然摆动。
        if (maid.hurtTime > 0 && TailStepClient.planted(maid) != null) {
            writer.put(layout.bindings().get(hit).tailId(), 0, 0, 0, 0);
            writer.put("Tail" + (base + 2), 0, 0, 0, 0);
        }
        if (base == 1 && layout.groups().size() < 2) return;
        // 与身体使用相同的循环规则，不能在拉扯第二轮把侧尾留在第一轮的末帧。
        double elapsed = Math.max(0, (maid.level().getGameTime() - MaidAnimationData.activeStart(maid) + partial) / 20.0);
        double t = MaidAnimationData.isLoopingAction(maid, id) ? elapsed % clip.length : Math.min(elapsed, clip.length);
        // 兽形尾巴在独立的 FOX 分支，不随人形 MAllbody 转身。不要在这里单独套用
        // 与人形根骨反向的大幅平移和转向，尾节的弯折和拉伸仍照常播放。
        boolean foxTurn = "tail_step_break".equals(id) && GeckoForm.foxVisible(maid);
        var context = new YsmKeyframeExpression.Context(t, maid.getHealth(), maid.getMaxHealth());
        var values = new float[3];
        for (var channel : clip.channels) {
            String from = channel.bone();
            String to;
            if (foxTurn && (from.equals("MTail") || from.equals("Tail") && channel.offset() == 3)) continue;
            if (from.equals("MTail")) {
                to = "MTail" + (1 + (base - 1) / 7);
            } else if (from.equals("Tail") || from.length() == 5 && from.startsWith("Tail")
                    && from.charAt(4) >= '2' && from.charAt(4) <= '7') {
                if (base == 1) continue;
                to = "Tail" + (from.equals("Tail") ? base : base + from.charAt(4) - '1');
            } else continue;
            channel.sampleInto(context, values, 0);
            if (channel.offset() == 0) {
                writer.put(to, 0, (float) Math.toRadians(-values[0]), (float) Math.toRadians(-values[1]),
                        (float) Math.toRadians(values[2]));
            } else writer.put(to, channel.offset(), values[0], values[1], values[2]);
        }
    }

    static void ysm(EntityMaid maid, TailGroups.Layout layout, Map<String, Object> bones,
                    float partial, YsmPoseBuffer saved) throws ReflectiveOperationException {
        var access = YsmAccess.pose();
        apply(maid, layout, partial, (name, offset, x, y, z) -> {
            var bone = bones.get(name);
            if (bone == null) return;
            Vector3f bind = offset == 0 ? access.bindRotation(bone) : null;
            for (int i = 0; i < 3; i++) {
                float value = (i == 0 ? x : i == 1 ? y : z) + (bind == null ? 0 : bind.get(i));
                saved.add(bone, offset + i, access.read(bone, offset + i));
                access.write(bone, offset + i, value);
            }
        });
    }
}
