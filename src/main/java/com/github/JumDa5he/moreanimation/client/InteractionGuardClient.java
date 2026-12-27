package com.github.JumDa5he.moreanimation.client;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.fml.common.Mod;
@Mod.EventBusSubscriber(modid="moreanimation",value=Dist.CLIENT)
public final class InteractionGuardClient {
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { InteractionAnimationGuard.clearClient();ProtectedExpressionBones.reload();MaidAnimationData.clearClientExpressionPlayback(); }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if(event.getLevel().isClientSide())MaidAnimationData.clearClientExpressionPlayback();
    }
    @Mod.EventBusSubscriber(modid="moreanimation",value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.MOD)
    public static final class Reload {
        @SubscribeEvent public static void register(net.minecraftforge.client.event.RegisterClientReloadListenersEvent e){
            e.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)manager->net.minecraft.client.Minecraft.getInstance().execute(()->{
                FaceInteractionState.requestStop();TailInteractionState.requestStop();ProtectedExpressionBones.reload();
            }));
        }
    }
}
