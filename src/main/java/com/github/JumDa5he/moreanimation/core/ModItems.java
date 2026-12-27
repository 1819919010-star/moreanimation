package com.github.JumDa5he.moreanimation.core;

import net.minecraft.world.item.Item;
import com.github.JumDa5he.moreanimation.sack.FilledMaidSackItem;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModItems {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, "moreanimation");

    public static final RegistryObject<Item> EXPRESSION_ITEM = ITEMS.register("expression_item",
            () -> new ExpressionItem(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> GROOMING_BRUSH = ITEMS.register("grooming_brush", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> MAID_SACK = ITEMS.register("maid_sack",
            () -> new Item(new Item.Properties().stacksTo(16)));
    public static final RegistryObject<Item> FILLED_MAID_SACK = ITEMS.register("filled_maid_sack", FilledMaidSackItem::new);
    public static final RegistryObject<Item> HAND = ITEMS.register("hand",
            () -> new HandItem(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> JADE_FOOT = ITEMS.register("jade_foot",
            () -> new JadeFootItem(new Item.Properties().stacksTo(1)));
}
