package com.github.JumDa5he.moreanimation.facecake;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class FaceCakeConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        ENABLED = builder.comment("启用使用蛋糕糊在女仆脸上的实验互动。")
                .define("enableFaceCakeExperimental", true);
        SPEC = builder.build();
    }
    @SubscribeEvent public static void changed(ModConfigEvent event) {
        if (event.getConfig().getSpec() != SPEC || event instanceof ModConfigEvent.Unloading) return;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) server.execute(() -> {
            if (!ENABLED.get()) FaceCakeServer.clearDisabled(server);
        });
    }
    private FaceCakeConfig() {}
}
