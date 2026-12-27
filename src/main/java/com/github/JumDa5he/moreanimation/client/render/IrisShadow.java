package com.github.JumDa5he.moreanimation.client.render;

import net.neoforged.fml.ModList;
import org.apache.logging.log4j.LogManager;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * 查询能力只绑定一次，缺失或运行中失效均保留原版世界绘制范围的判断。
 */
final class IrisShadow {
    private static MethodHandle query = bind();

    private IrisShadow() {
    }

    private static MethodHandle bind() {
        try {
            var mods = ModList.get();
            if (mods == null || !mods.isLoaded("iris")) return null;
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api, "isRenderingShadowPass",
                    MethodType.methodType(boolean.class)).bindTo(instance);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (error.getCause() instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            LogManager.getLogger().warn("当前 Iris 未提供阴影遍次查询接口", error);
            return null;
        }
    }

    static boolean active() {
        if (query == null) return false;
        try {
            return (boolean) query.invokeExact();
        } catch (Throwable failure) {
            if (failure instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            query = null;
            LogManager.getLogger().warn("Iris 阴影查询失效，本次运行仅使用原版世界绘制入口", failure);
            return false;
        }
    }
}
