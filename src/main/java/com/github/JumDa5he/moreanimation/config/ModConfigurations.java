package com.github.JumDa5he.moreanimation.config;

import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import com.github.JumDa5he.moreanimation.collision.GripViewConfig;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeConfig;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualConfig;
import com.github.JumDa5he.moreanimation.moodvfx.client.MoodVisualClientConfig;
import com.github.JumDa5he.moreanimation.sack.SackConfig;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketRenderConfig;
import com.github.JumDa5he.moreanimation.sleepblanket.SleepBlanketConfig;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/**
 * 统一登记原有配置文件，保留类型、文件名和存档作用域。
 */
public final class ModConfigurations {
    private ModConfigurations() {
    }

    public static void register(ModLoadingContext context) {
        context.registerConfig(ModConfig.Type.COMMON, MoreAnimationConfig.SPEC);

        context.registerConfig(ModConfig.Type.SERVER, CollisionReactionConfig.SPEC, "moreanimation-collision-server.toml");
        context.registerConfig(ModConfig.Type.SERVER, AutoGroomConfig.SPEC, "moreanimation-grooming-server.toml");
        context.registerConfig(ModConfig.Type.SERVER, FaceCakeConfig.SPEC, "moreanimation-face-cake-server.toml");
        context.registerConfig(ModConfig.Type.SERVER, MoodVisualConfig.SERVER_SPEC, "moreanimation-mood-visual-server.toml");
        context.registerConfig(ModConfig.Type.SERVER, SackConfig.SERVER_SPEC, "moreanimation-sack-server.toml");
        context.registerConfig(ModConfig.Type.SERVER, SleepBlanketConfig.SPEC, "moreanimation-sleep-blanket-server.toml");

        context.registerConfig(ModConfig.Type.CLIENT, GripViewConfig.SPEC, "moreanimation-grip-client.toml");
        context.registerConfig(ModConfig.Type.CLIENT, MoodVisualClientConfig.SPEC, "moreanimation-mood-visual-client.toml");
        context.registerConfig(ModConfig.Type.CLIENT, SackConfig.CLIENT_SPEC, "moreanimation-sack-client.toml");
        context.registerConfig(ModConfig.Type.CLIENT, BlanketRenderConfig.SPEC, "moreanimation-blanket-client.toml");
    }
}
