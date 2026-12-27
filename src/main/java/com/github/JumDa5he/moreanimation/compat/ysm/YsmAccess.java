package com.github.JumDa5he.moreanimation.compat.ysm;

import net.minecraftforge.fml.ModList;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * 本版本运行时的唯一签名表。只有在实际进入 YSM 渲染时加载，不向普通客户端和专用服务端引入硬依赖。
 */
public final class YsmAccess {
    private static final String PREFIX = "com.elfmcys.yesstevemodel.";
    public static final String VERSION = "2.6.5-forge+mc1.20.1";
    private static final String[] COMPONENTS = {
            "Oo0Oo0o00O00Oo0OOoOOoooo", "o0OOooo0o0OO00OoOOOo0o0O", "O00OOOooOoooOoo0o0o0oO0O",
            "oOOOo0OOO0ooooo0O00OO0o0", "OOOOo0O0oO0OOo0O0O0Oo0O0", "Ooooo0oooO0oooOOOoO0000O",
            "oo0OoO00oOoo000O0000o0oo", "oooooooOOoOOoO00OooOo00O", "Oo00o0OooOOo0ooOoo0oO0o0"};

    private static YsmAccess instance;
    public final Method entity, model, bones, name, bind, hidden, childrenHidden, locate, location;
    private final Method[] readers = new Method[9];
    private final Method[] writers = new Method[9];
    private final Class<?> bone;
    final YsmChannels channels;

    /** 仅查加载器元数据，资源准备线程不触发模型类初始化。 */
    public static boolean supported() {
        return VERSION.equals(version());
    }

    private static String version() {
        return ModList.get().getModContainerById("yes_steve_model")
                .map(c -> c.getModInfo().getVersion().toString()).orElse("");
    }

    public static synchronized YsmAccess require() throws ReflectiveOperationException {
        if (instance == null) instance = new YsmAccess();
        return instance;
    }

    private YsmAccess() throws ReflectiveOperationException {
        String version = version();
        if (!VERSION.equals(version)) throw new ClassNotFoundException("未经验证的 YSM 版本 " + version);
        Class<?> base = Class.forName(PREFIX + "o0000OoOooO0oo0o0oooo0Oo");
        Class<?> runtime = Class.forName(PREFIX + "OOOO0O0O000O000000oOOO0o");
        bone = Class.forName(PREFIX + "Oo0o00oOOo0OO000000O0oO0");
        entity = base.getMethod("OO00OOOOo0Ooo0oo0o0Oo0OO");
        model = checked(base, runtime, "OOOoOO000000o0o0oOooo0o0");
        bones = checked(runtime, Map.class, "O00OOOooOoooOoo0o0o0oO0O");
        location = runtime.getMethod("OO0O00oO0OOO00oOO0OoO0OO");
        name = checked(bone, String.class, "oOOo0Ooo0oOoo0O0OOOOo0oo");
        bind = checked(bone, Vector3f.class, "OO0ooO00OoO00o0OO0OOooO0");
        hidden = checked(bone, boolean.class, "OOOo0OOOoOO0O00Oo00ooOOO");
        childrenHidden = checked(bone, boolean.class, "oOo0o0000OOOO0OooooO00oo");
        locate = Class.forName(PREFIX + "OO0oo000o00O0O0oo00oO000").getMethod("oOOOooO00oo0oOooooOO0Oo0");
        for (int i = 0; i < readers.length; i++) {
            readers[i] = checked(bone, float.class, COMPONENTS[i]);
            writers[i] = checked(bone, void.class, COMPONENTS[i], float.class);
        }
        channels = new YsmChannels(readers, writers);
    }

    private static Method checked(Class<?> owner, Class<?> result, String name, Class<?>... args)
            throws NoSuchMethodException {
        Method method = owner.getMethod(name, args);
        if (!result.isAssignableFrom(method.getReturnType())) throw new NoSuchMethodException(method.toString());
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

    public void components(Method[] read, Method[] write) {
        System.arraycopy(readers, 0, read, 0, readers.length);
        System.arraycopy(writers, 0, write, 0, writers.length);
    }

    public Method pivot(int axis) throws NoSuchMethodException {
        return checked(bone, float.class, switch (axis) {
            case 0 -> "o0OOO0o0o0OOo000oO00o00O";
            case 1 -> "O0OooOo0oOOoOoOoOooO000o";
            case 2 -> "ooOO000o0O0OOOoO0Oo0o0Oo";
            default -> throw new IllegalArgumentException("枢轴越界");
        });
    }

    Method absolute(int axis) throws NoSuchMethodException {
        return checked(bone, float.class, switch (axis) {
            case 0 -> "Ooo0O0000OO0OOO0o0Oo0oOO";
            case 1 -> "o0o0Oooo00OoOoOOOooo0000";
            case 2 -> "ooooO0o00oO0Oo0OOo0O0O0o";
            default -> throw new IllegalArgumentException("坐标轴越界");
        });
    }

    Method track() throws NoSuchMethodException {
        return checked(bone, boolean.class, "O0ooooOO0oOo000O0Oo00OOO");
    }

    Method setTrack() throws NoSuchMethodException {
        return checked(bone, void.class, "o0OOooo0o0OO00OoOOOo0o0O", boolean.class);
    }
}
