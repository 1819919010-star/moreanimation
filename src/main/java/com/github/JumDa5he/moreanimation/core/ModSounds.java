package com.github.JumDa5he.moreanimation.core;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, MoreAnimation.MOD_ID);
    public static final DeferredHolder<SoundEvent, SoundEvent> SLAP = SOUNDS.register("slap", () ->
            SoundEvent.createVariableRangeEvent(ModResources.id("slap")));
    public static final DeferredHolder<SoundEvent, SoundEvent> TAIL_SNIFF = SOUNDS.register("tail_sniff", () ->
            SoundEvent.createVariableRangeEvent(ModResources.id("tail_sniff")));

    private ModSounds() {
    }
}
