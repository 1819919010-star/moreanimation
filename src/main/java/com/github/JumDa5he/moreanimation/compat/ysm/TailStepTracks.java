package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.client.TailStepClient;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import org.joml.Vector3f;

import java.util.Map;

/** 原文件按单尾制作。九尾模型按命中骨查到所属尾链，只让该链受压，其余尾巴保留各自的展开角。 */
public final class TailStepTracks {
    @FunctionalInterface
    public interface Writer<E extends Exception> {
        void put(String bone, int component, float x, float y, float z) throws E;
    }

    public static <E extends Exception> void apply(EntityMaid maid, TailGroups.Layout layout, float partial,
                                                    Writer<E> writer) throws E {
        String hit = TailStepClient.selected(maid);
        if (hit == null) return;
        var picked = layout.bindings().get(hit);
        if (picked == null) return;
        String id = MaidAnimationData.activeAction(maid);
        if (!ActionCatalog.has(id, ActionCatalog.Trait.TAIL_STEP)) return;
        var clip = YsmClipLibrary.get(id);
        if (clip == null) return;
        TailGroups.Group group = null;
        for (var candidate : layout.groups()) {
            if (candidate.id().equals(picked.tailId())) {
                group = candidate;
                break;
            }
        }
        if (group == null || group.chain().size() != 7) return;
        var first = group.chain().get(0);
        if (first.length() > 6 || !TailGroups.numbered(first, "Tail")) return;
        int base = first.equals("Tail") ? 1 : Integer.parseInt(first.substring(4));
        if (base < 1 || base > 57 || (base - 1) % 7 != 0) return;
        // 只在踩实受击的瞬间阻止受击动画把压痕抽离脚底，平时保留未打帧尾节的自然摆动。
        if (maid.hurtTime > 0 && TailStepClient.planted(maid) != null) {
            writer.put(first, 0, 0, 0, 0);
            writer.put(group.chain().get(2), 0, 0, 0, 0);
        }
        if (layout.groups().size() < 2) return;
        // 与身体使用相同的循环规则，不能在拉扯第二轮把侧尾留在第一轮的末帧。
        double elapsed = Math.max(0, (maid.level().getGameTime() - MaidAnimationData.activeStart(maid) + partial) / 20.0);
        double t = MaidAnimationData.isLoopingAction(maid, id) ? elapsed % clip.length : Math.min(elapsed, clip.length);
        var context = new YsmKeyframeExpression.Context(t, maid.getHealth(), maid.getMaxHealth());
        var values = new float[3];
        for (var channel : clip.channels) {
            String from = channel.bone();
            String to;
            if (from.equals("MTail")) {
                to = "MTail" + (1 + (base - 1) / 7);
            } else if (from.equals("Tail") || from.length() == 5 && from.startsWith("Tail")
                    && from.charAt(4) >= '2' && from.charAt(4) <= '7') {
                if (base == 1) continue;
                to = group.chain().get(from.equals("Tail") ? 0 : from.charAt(4) - '1');
                float reset = channel.offset() == 6 ? 1 : 0;
                writer.put(from, channel.offset(), reset, reset, reset);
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
        var access = YsmAccess.require();
        apply(maid, layout, partial, (name, offset, x, y, z) -> {
            var bone = bones.get(name);
            if (bone == null) return;
            Vector3f bind = offset == 0 ? (Vector3f) access.bind.invoke(bone) : null;
            for (int i = 0; i < 3; i++) {
                float value = (i == 0 ? x : i == 1 ? y : z) + (bind == null ? 0 : bind.get(i));
                saved.add(bone, offset + i, access.read(bone, offset + i));
                access.write(bone, offset + i, value);
            }
        });
    }
}
