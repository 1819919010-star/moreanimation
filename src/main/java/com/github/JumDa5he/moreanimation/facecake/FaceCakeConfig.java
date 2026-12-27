package com.github.JumDa5he.moreanimation.facecake;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

@EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class FaceCakeConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        ENABLED = builder.comment("启用使用蛋糕糊在女仆脸上的实验互动。")
                .define("enableFaceCakeExperimental", true);
        SPEC = builder.build();
    }

    @SubscribeEvent
    public static void changed(ModConfigEvent event) {
        if (event.getConfig().getSpec() != SPEC || event instanceof ModConfigEvent.Unloading) return;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) server.execute(() -> {
            if (!ENABLED.get()) FaceCakeServer.clearDisabled(server);
        });
    }

    private FaceCakeConfig() {
    }
}
