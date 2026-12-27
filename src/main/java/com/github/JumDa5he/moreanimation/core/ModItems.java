package com.github.JumDa5he.moreanimation.core;

import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("moreanimation");

    public static final DeferredItem<Item> EXPRESSION_ITEM = ITEMS.registerItem("expression_item",
            props -> new ExpressionItem(props.stacksTo(1)));
    public static final DeferredItem<Item> MAID_SACK = ITEMS.registerItem("maid_sack", props -> new Item(props.stacksTo(16)));
    public static final DeferredItem<com.github.JumDa5he.moreanimation.sack.FilledMaidSackItem> FILLED_MAID_SACK =
            ITEMS.register("filled_maid_sack", com.github.JumDa5he.moreanimation.sack.FilledMaidSackItem::new);
    public static final DeferredItem<Item> HAND = ITEMS.registerItem("hand",
            props -> new HandItem(props.stacksTo(1)));
    public static final DeferredItem<Item> GROOMING_BRUSH = ITEMS.registerItem("grooming_brush", props -> new Item(props.stacksTo(1)));
    public static final DeferredItem<Item> JADE_FOOT = ITEMS.registerItem("jade_foot",
            props -> new JadeFootItem(props.stacksTo(1)));
}
