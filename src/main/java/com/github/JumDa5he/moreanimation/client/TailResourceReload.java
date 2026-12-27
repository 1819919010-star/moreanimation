package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmSignatures;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmIkResources;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

import java.util.Map;

@EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT)
public final class TailResourceReload extends SimplePreparableReloadListener<TailResourceReload.Prepared> {
    record Prepared(YsmIkResources ysm, Map<String, AnimationTracks> tracks) {}

    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new TailResourceReload());
    }

    @Override
    protected Prepared prepare(ResourceManager manager, ProfilerFiller profiler) {
        // 这里只读内置资源，骨架接入仍在运行时按实际接口独立核对。
        if (!ModList.get().isLoaded(YsmSignatures.ID)) return new Prepared(null, Map.of());
        return new Prepared(YsmIkResources.prepare(manager), AnimationTracks.read(manager, ActionCatalog.Source.MAIN));
    }

    @Override
    protected void apply(Prepared data, ResourceManager manager, ProfilerFiller profiler) {
        FaceInteractionState.requestStop();
        TailInteractionState.reloadPoses();
        GeckoTailAnchors.clear();
        ProtectedExpressionBones.reload();
        YsmIkResources.install(data.ysm);
        AnimationTracks.install(data.tracks);
    }
}
