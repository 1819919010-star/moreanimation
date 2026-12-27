package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.CarpetBlock;

import java.util.EnumSet;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class BlanketCarpets {
    private static final Map<ResourceLocation, DyeColor> COLORS = EnumSet.allOf(DyeColor.class).stream()
            .collect(Collectors.toUnmodifiableMap(color -> ModResources.vanilla(color.getName() + "_carpet"), Function.identity()));

    /**
     * 核对原版注册项，不把苔藓地毯或模组仿制地毯算作十六色地毯。
     */
    public static DyeColor color(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem item) || !(item.getBlock() instanceof CarpetBlock))
            return null;
        var id = BuiltInRegistries.ITEM.getKey(item);
        return id != null && id.equals(BuiltInRegistries.BLOCK.getKey(item.getBlock())) ? COLORS.get(id) : null;
    }

    private BlanketCarpets() {
    }
}
