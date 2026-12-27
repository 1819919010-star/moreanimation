package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmAccess;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmIkResources;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;

@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class TailResourceReload extends SimplePreparableReloadListener<TailResourceReload.Prepared> {
    record Prepared(YsmIkResources ysm, Map<String, AnimationTracks> tracks) {}

    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new TailResourceReload());
    }

    @Override
    protected Prepared prepare(ResourceManager manager, ProfilerFiller profiler) {
        if (!YsmAccess.supported()) return new Prepared(null, Map.of());
        return new Prepared(YsmIkResources.prepare(manager), AnimationTracks.read(manager, ActionCatalog.Source.MAIN));
    }

    @Override
    protected void apply(Prepared data, ResourceManager manager, ProfilerFiller profiler) {
        TailInteractionState.reloadPoses();
        GeckoTailAnchors.clear();
        YsmIkResources.install(data.ysm);
        AnimationTracks.install(data.tracks);
    }
}
