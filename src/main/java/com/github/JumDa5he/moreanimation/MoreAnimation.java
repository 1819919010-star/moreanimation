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
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(MoreAnimation.MOD_ID)
public class MoreAnimation {
    public static final String MOD_ID = "moreanimation";

    // 较早的 Forge 47 只创建无参入口。把兼容调用留在这里，避免每个模块各自获取全局上下文。
    @SuppressWarnings("removal")
    public MoreAnimation() {
        this(ModLoadingContext.get(), FMLJavaModLoadingContext.get().getModEventBus());
    }

    public MoreAnimation(FMLJavaModLoadingContext context) {
        this(ModLoadingContext.class.cast(context), context.getModEventBus());
    }

    private MoreAnimation(ModLoadingContext context, IEventBus modBus) {
        CustomPackInstaller.install();
        GameLostAnimation.init();
        MoreAnimationNetwork.init();
        ModConfigurations.register(context);
        ModItems.ITEMS.register(modBus);
        SleepBlankets.ENTITIES.register(modBus);
        ModSounds.SOUNDS.register(modBus);
        ModCreativeTabs.TABS.register(modBus);
        modBus.addListener(this::addCreativeTabItems);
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
