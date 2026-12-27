package com.github.JumDa5he.moreanimation.compat.ysm;

import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * 记录单次绘制的分量。允许同一分量被多次写入，退出时逆序复原。
 */
final class YsmPoseBuffer {
    private Object[] bones = new Object[48];
    private byte[] components = new byte[bones.length];
    private float[] values = new float[bones.length];
    private String[] names;
    private int size;

    int size() {
        return size;
    }

    void add(Object bone, int component, float value) {
        add(bone, component, value, null);
    }

    void add(Object bone, int component, float value, String name) {
        if (size == bones.length) {
            int next = bones.length * 2;
            bones = Arrays.copyOf(bones, next);
            components = Arrays.copyOf(components, next);
            values = Arrays.copyOf(values, next);
            if (names != null) names = Arrays.copyOf(names, next);
        }
        if (name != null && names == null) names = new String[bones.length];
        if (names != null) names[size] = name;
        bones[size] = bone;
        components[size] = (byte) component;
        values[size++] = value;
    }

    void reapply(YsmChannels channels, YsmPoseBuffer undo) throws ReflectiveOperationException {
        reapply(channels, undo, null);
    }

    void reapply(YsmChannels channels, YsmPoseBuffer undo, ToIntFunction<String> selection)
            throws ReflectiveOperationException {
        int mask = 7;
        for (int i = 0; i < size; i++) {
            int component = components[i];
            // 会话未变时也允许动作退出。按连续骨名重查一次，仅重申两次求值共同占有的分量。
            if (selection != null) {
                if (names == null || names[i] == null) continue;
                if (i == 0 || names[i] != names[i - 1]) mask = selection.applyAsInt(names[i]);
                if ((mask & (1 << (component / 3))) == 0) continue;
            }
            Object bone = bones[i];
            float previous = channels.read(bone, component);
            if (Float.floatToIntBits(previous) == Float.floatToIntBits(values[i])) continue;
            // 在两次绘制钩子之间，外部控制器也可能写入原先未动过的受保护通道。
            undo.add(bone, component, previous);
            channels.write(bone, component, values[i]);
        }
    }

    void restore(YsmChannels channels, Consumer<Throwable> onFailure) {
        for (int i = size - 1; i >= 0; i--) {
            try {
                channels.write(bones[i], components[i], values[i]);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                onFailure.accept(ex);
            }
        }
        clear();
    }

    void clear() {
        Arrays.fill(bones, 0, size, null);
        if (names != null) Arrays.fill(names, 0, size, null);
        size = 0;
    }
}
