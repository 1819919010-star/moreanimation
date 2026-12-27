package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.client.LeanLookGaze;
import com.github.JumDa5he.moreanimation.compat.network.GroomingInput;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class GroomingReload {
    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent e) {
        e.registerReloadListener((ResourceManagerReloadListener) manager -> Minecraft.getInstance().execute(() -> {
            if (GroomingClient.own() != null) GroomingClient.send(GroomingInput.EXIT);
            GroomingTails.clear();
            GroomingGeometry.clear();
            GroomingYsm.clear();
            GroomingClient.endRotation();
            LeanLookGaze.reload();
        }));
    }
}
