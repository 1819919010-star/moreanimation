package com.github.JumDa5he.moreanimation.compat.ysm;

import java.util.Arrays;
import java.util.function.Consumer;

/**
 * 记录单次绘制的分量。允许同一分量被多次写入，退出时逆序复原。
 */
final class YsmPoseBuffer {
    private Object[] bones = new Object[48];
    private byte[] components = new byte[bones.length];
    private float[] values = new float[bones.length];
    private int size;

    int size() {
        return size;
    }

    void add(Object bone, int component, float value) {
        if (size == bones.length) {
            int next = bones.length * 2;
            bones = Arrays.copyOf(bones, next);
            components = Arrays.copyOf(components, next);
            values = Arrays.copyOf(values, next);
        }
        bones[size] = bone;
        components[size] = (byte) component;
        values[size++] = value;
    }

    void reapply(YsmChannels channels, YsmPoseBuffer undo) throws ReflectiveOperationException {
        for (int i = 0; i < size; i++) {
            int component = components[i];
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
        size = 0;
    }
}
