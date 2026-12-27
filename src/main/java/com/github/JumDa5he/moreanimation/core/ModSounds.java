package com.github.JumDa5he.moreanimation.core;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MoreAnimation.MOD_ID);
    public static final RegistryObject<SoundEvent> SLAP = SOUNDS.register("slap", () ->
            SoundEvent.createVariableRangeEvent(ModResources.id("slap")));
    public static final RegistryObject<SoundEvent> TAIL_SNIFF = SOUNDS.register("tail_sniff", () ->
            SoundEvent.createVariableRangeEvent(ModResources.id("tail_sniff")));

    private ModSounds() {
    }
}
