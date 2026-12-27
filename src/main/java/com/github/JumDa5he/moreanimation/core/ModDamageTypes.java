package com.github.JumDa5he.moreanimation.core;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.level.Level;

public final class ModDamageTypes {
    public static final ResourceKey<DamageType> PLAYING = ResourceKey.create(Registries.DAMAGE_TYPE,
            ModResources.id("playing"));

    private ModDamageTypes() {
    }

    public static DamageSource playing(Level level) {
        return new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(PLAYING));
    }
}
