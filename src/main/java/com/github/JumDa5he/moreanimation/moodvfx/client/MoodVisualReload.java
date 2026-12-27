package com.github.JumDa5he.moreanimation.moodvfx.client;

import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class MoodVisualReload {
    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resource -> Minecraft.getInstance().execute(MoodVisualClient::reload));
    }

    private MoodVisualReload() {
    }
}
