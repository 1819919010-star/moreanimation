package com.github.JumDa5he.moreanimation;

import com.github.JumDa5he.moreanimation.compat.animation.GameLostAnimation;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.compat.util.CustomPackInstaller;
import com.github.JumDa5he.moreanimation.config.ModConfigurations;
import com.github.JumDa5he.moreanimation.core.ModCreativeTabs;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.JumDa5he.moreanimation.core.ModSounds;
import com.github.JumDa5he.moreanimation.sleepblanket.SleepBlankets;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

@Mod(MoreAnimation.MOD_ID)
public class MoreAnimation {
    public static final String MOD_ID = "moreanimation";

    public MoreAnimation(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(MoreAnimationNetwork::register);
        GameLostAnimation.init();
        CustomPackInstaller.install();

        ModConfigurations.register(modContainer);
        SleepBlankets.ENTITIES.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModSounds.SOUNDS.register(modEventBus);
        ModCreativeTabs.TABS.register(modEventBus);
        modEventBus.addListener(this::addCreativeTabItems);
    }

    private void addCreativeTabItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(ModItems.EXPRESSION_ITEM);
            event.accept(ModItems.HAND);
            event.accept(ModItems.JADE_FOOT);
            event.accept(ModItems.GROOMING_BRUSH);
            event.accept(ModItems.MAID_SACK);
        }
    }
}
