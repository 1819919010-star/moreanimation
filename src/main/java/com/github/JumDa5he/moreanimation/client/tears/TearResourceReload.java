package com.github.JumDa5he.moreanimation.client.tears;

import com.github.JumDa5he.moreanimation.compat.ysm.YsmTearAnchors;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class TearResourceReload {
    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> Minecraft.getInstance().execute(() -> {
            LocalTears.reload();
            TearProfile.clear();
            YsmTearAnchors.clear();
            com.github.JumDa5he.moreanimation.facecake.FaceCakeRenderer.clear();
        }));
    }
}
