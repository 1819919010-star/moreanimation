package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class SleepBlankets {
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MoreAnimation.MOD_ID);
    public static final RegistryObject<EntityType<SleepBlanketEntity>> TYPE = ENTITIES.register("sleep_blanket",
            () -> EntityType.Builder.<SleepBlanketEntity>of(SleepBlanketEntity::new, MobCategory.MISC)
                    .sized(0.1F, 0.1F).clientTrackingRange(8).updateInterval(20)
                    .build(MoreAnimation.MOD_ID + ":sleep_blanket"));
    private SleepBlankets() {}
}
