package com.github.JumDa5he.moreanimation.core;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import net.minecraft.ResourceLocationException;
import net.minecraft.resources.ResourceLocation;

/**
 * 内置资源必须有明确的命名空间。沿用 1.20.1 各 Forge 小版本共有的解析入口。
 */
public final class ModResources {
    private ModResources() {
    }

    public static ResourceLocation id(String path) {
        return require(MoreAnimation.MOD_ID, path);
    }

    public static ResourceLocation vanilla(String path) {
        return require("minecraft", path);
    }

    private static ResourceLocation require(String namespace, String path) {
        ResourceLocation value = ResourceLocation.tryBuild(namespace, path);
        if (value == null) throw new ResourceLocationException(namespace + ":" + path);
        return value;
    }
}
