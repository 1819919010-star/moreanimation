package com.github.JumDa5he.moreanimation.compat.ysm;

import it.unimi.dsi.fastutil.ints.Int2ReferenceMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;

import static com.github.JumDa5he.moreanimation.compat.ysm.YsmSignatures.*;

/**
 * 只有实际使用 YSM 时绑定。骨架、定位器、姿态和玩家附件各自校验，缺项不影响其他能力。
 */
public final class YsmAccess {
    private static final String[] COMPONENTS = {
            "oOo0OO0O0o000OO0O000oo0o", "oOoo00O0o0oO0o0oO00OO0O0", "OO000o0ooOooooOOOOO0Ooo0",
            "OOo0o0000Ooo0o00OO0oOOoO", "Oo0O0OoOo0O0oOoo0000O0oO", "O0o0OoOOooOo0O0OOoo0Oo00",
            "OoooO0OO0000O00oo0Oo00OO", "oOOO00ooO0oOOoOOo0OoOOOo", "ooOooOO0oO00o00o0o0oOOoO"};
    // 无参反射共用空参数表，避免给每名女仆的每次渲染都创建临时数组。
    private static final Object[] NO_ARGS = new Object[0];
    private static volatile YsmAccess instance;
    private static ReflectiveOperationException missingSkeleton;
    public final Method entity, model, bones, name, bind, hidden, childrenHidden, locate, location;
    private final Method[] readers = new Method[9], writers = new Method[9];
    private final ReflectiveOperationException missingGeometry, missingPose;

    final YsmChannels channels;

    static YsmAccess skeleton() throws ReflectiveOperationException {
        var ready = instance;
        return ready == null ? initialize() : ready;
    }

    private static synchronized YsmAccess initialize() throws ReflectiveOperationException {
        if (missingSkeleton != null) throw missingSkeleton;
        if (instance == null) {
            try {
                instance = new YsmAccess();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                missingSkeleton = new ReflectiveOperationException("无法读取 YSM 骨架", error);
                throw missingSkeleton;
            }
        }
        return instance;
    }

    public static YsmAccess require() throws ReflectiveOperationException {
        var access = skeleton();
        if (access.missingGeometry != null) throw access.missingGeometry;
        return access;
    }

    public static YsmAccess pose() throws ReflectiveOperationException {
        var access = skeleton();
        if (access.missingPose != null) throw access.missingPose;
        return access;
    }

    Entity owner(Object animatable) throws ReflectiveOperationException {
        return (Entity) entity.invoke(animatable, NO_ARGS);
    }

    Object runtime(Object animatable) throws ReflectiveOperationException {
        return model.invoke(animatable, NO_ARGS);
    }

    Int2ReferenceMap<?> boneMap(Object runtime) throws ReflectiveOperationException {
        return (Int2ReferenceMap<?>) bones.invoke(runtime, NO_ARGS);
    }

    Vector3f bindRotation(Object bone) throws ReflectiveOperationException {
        return (Vector3f) bind.invoke(bone, NO_ARGS);
    }

    String boneName(Object bone) throws ReflectiveOperationException {
        return (String) name.invoke(bone, NO_ARGS);
    }

    private YsmAccess() throws ReflectiveOperationException {
        Class<?> base = type(BASE), runtime = type(MODEL), bone = type(BONE);
        entity = method(base, Entity.class, ENTITY);
        model = method(base, runtime, RUNTIME);
        bones = method(runtime, Int2ReferenceMap.class, BONES);
        name = method(bone, String.class, NAME);

        Method hide = null, hideChildren = null, node = null, locator = null;
        ReflectiveOperationException unavailable = null;
        try {
            hide = method(bone, boolean.class, "OoOO0o0O00o00OoOO0OO0OOo");
            hideChildren = method(bone, boolean.class, "O0oo0O0O0O0oO0oooOOo00o0");
            node = method(type(NATIVE_BONE), Object.class, "oO0O000o0oooOOO0O0oooOO0");
            locator = method(runtime, Object.class, "O0O0o0Oo0Oo00O0OooO00oOo");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            unavailable = new ReflectiveOperationException("无法读取 YSM 定位器", error);
        }
        hidden = hide;
        childrenHidden = hideChildren;
        locate = node;
        location = locator;
        missingGeometry = unavailable;

        Method initial = null;
        YsmChannels access = null;
        unavailable = null;
        try {
            initial = method(bone, Vector3f.class, "O0OO0O0o00o0o00oOoO0o0oO");
            for (int i = 0; i < COMPONENTS.length; i++) {
                readers[i] = method(bone, float.class, COMPONENTS[i]);
                writers[i] = method(bone, void.class, COMPONENTS[i], float.class);
            }
            access = new YsmChannels(readers, writers);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            unavailable = new ReflectiveOperationException("无法写入 YSM 姿态", error);
        }
        bind = initial;
        channels = access;
        missingPose = unavailable;
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, YsmAccess.class.getClassLoader());
    }

    private static Method method(Class<?> owner, Class<?> result, String name, Class<?>... arguments)
            throws NoSuchMethodException {
        Method method = owner.getMethod(name, arguments);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers()))
            throw new NoSuchMethodException(method.toString());
        return method;
    }

    float read(Object target, int component) throws ReflectiveOperationException {
        return channels.read(target, component);
    }

    void write(Object target, int component, float value) throws ReflectiveOperationException {
        channels.write(target, component, value);
    }

    Method[] setterMethods() {
        return writers.clone();
    }

    public void components(Method[] read, Method[] write) throws ReflectiveOperationException {
        if (missingPose != null) throw missingPose;
        System.arraycopy(readers, 0, read, 0, readers.length);
        System.arraycopy(writers, 0, write, 0, writers.length);
    }

    public Method writer(int index) throws ReflectiveOperationException {
        if (missingPose != null) throw missingPose;
        return writers[index];
    }

    public Field bufferOffset() throws ReflectiveOperationException {
        var field = locate.getDeclaringClass().getDeclaredField("oO0O000o0oooOOO0O0oooOO0");
        if (field.getType() != int.class || Modifier.isStatic(field.getModifiers()) || !field.trySetAccessible())
            throw new NoSuchFieldException(field.toString());
        return field;
    }

    record Gaze(Field yaw, Field pitch) {
    }

    static Gaze gaze(Class<?> type) throws ReflectiveOperationException {
        return new Gaze(angle(type, "OO000o0ooOooooOOOOO0Ooo0"), angle(type, "Oo0O0OoOo0O0oOoo0000O0oO"));
    }

    private static Field angle(Class<?> type, String name) throws ReflectiveOperationException {
        var field = type.getField(name);
        if (field.getType() != float.class || Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers()))
            throw new NoSuchFieldException(field.toString());
        return field;
    }

    record PlayerModel(Method available, Method data, Method enabled) {
        boolean active(Player player) throws ReflectiveOperationException {
            if (!Boolean.TRUE.equals(available.invoke(null))) return false;
            Object attachment = ((Optional<?>) data.invoke(null, player)).orElse(null);
            return attachment != null && Boolean.TRUE.equals(enabled.invoke(attachment));
        }
    }

    static PlayerModel playerModel() throws ReflectiveOperationException {
        var available = type(PREFIX + "YesSteveModel").getMethod("isAvailable");
        var attachment = type(PREFIX + "OoooO0OO0000O00oo0Oo00OO");
        var data = attachment.getMethod("oOoo00O0o0oO0o0oO00OO0O0", Player.class);
        if (!Modifier.isStatic(available.getModifiers()) || available.getReturnType() != boolean.class
                || !Modifier.isStatic(data.getModifiers()) || data.getReturnType() != Optional.class)
            throw new NoSuchMethodException("YSM 玩家附件接口已改变");
        return new PlayerModel(available, data, method(attachment, boolean.class, "oOooO00OOooOO0ooo000o0o0"));
    }
}
