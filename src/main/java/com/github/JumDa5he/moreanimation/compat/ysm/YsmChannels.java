package com.github.JumDa5he.moreanimation.compat.ysm;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 将已校验的 YSM 分量方法一次绑定为浮点读写，采样和逆序还原共用，避免每次反射产生装箱与参数数组。 */
final class YsmChannels {
    private final MethodHandle[] readers, writers;

    YsmChannels(Method[] read, Method[] write) throws IllegalAccessException {
        var lookup = MethodHandles.publicLookup();
        var getter = MethodType.methodType(float.class, Object.class);
        var setter = MethodType.methodType(void.class, Object.class, float.class);
        readers = new MethodHandle[read.length];
        writers = new MethodHandle[write.length];
        for (int i = 0; i < read.length; i++) {
            readers[i] = lookup.unreflect(read[i]).asType(getter);
            writers[i] = lookup.unreflect(write[i]).asType(setter);
        }
    }

    float read(Object bone, int component) throws InvocationTargetException {
        try {
            return (float) readers[component].invokeExact(bone);
        } catch (Throwable error) {
            throw new InvocationTargetException(error);
        }
    }

    void write(Object bone, int component, float value) throws InvocationTargetException {
        try {
            writers[component].invokeExact(bone, value);
        } catch (Throwable error) {
            throw new InvocationTargetException(error);
        }
    }
}
