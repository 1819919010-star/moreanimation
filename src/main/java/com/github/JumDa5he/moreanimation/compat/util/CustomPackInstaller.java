package com.github.JumDa5he.moreanimation.compat.util;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;

/**
 * 由 Forge 解析资源根，开发目录和正式包共用同一套安装与冲突处理。
 */
public final class CustomPackInstaller {
    private static final Logger LOGGER = LogManager.getLogger();
    private static final String PACK = "touhou_little_maid-1.0.0";

    private CustomPackInstaller() {
    }

    public static void install() {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        try {
            var info = ModList.get().getModContainerById(MoreAnimation.MOD_ID).orElseThrow().getModInfo();
            var source = info.getOwningFile().getFile().findResource("tlm_custom_pack", PACK, "assets");
            var destination = FMLPaths.GAMEDIR.get().resolve("tlm_custom_pack").resolve(PACK);
            var result = PackUpgrade.install(source, destination, info.getVersion().toString(),
                    (file, reason) -> LOGGER.warn("保留本地资源 {}，{}", file, reason));
            LOGGER.info("女仆资源检查完成，写入 {}，未变 {}，保留 {}",
                    result.written(), result.unchanged(), result.preserved());
        } catch (IOException | RuntimeException e) {
            LOGGER.error("无法完成女仆资源检查，保留已有文件", e);
        }
    }
}
