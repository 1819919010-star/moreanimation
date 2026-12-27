package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientKeyMappings {
    public static final KeyMapping BONE_HIT_DEBUG = new KeyMapping("key.moreanimation.bone_hit_debug",
            KeyConflictContext.IN_GAME, KeyModifier.NONE, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F8,
            "key.categories.moreanimation");
    public static final KeyMapping ACTIVE_PUSH = new KeyMapping("key.moreanimation.active_push",
            KeyConflictContext.IN_GAME, KeyModifier.CONTROL, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R,
            "key.categories.moreanimation");
    public static final KeyMapping ACTIVE_PULL = new KeyMapping("key.moreanimation.active_pull",
            KeyConflictContext.IN_GAME, KeyModifier.CONTROL, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F,
            "key.categories.moreanimation");
    public static final KeyMapping LIFT_JUMP = new KeyMapping("key.moreanimation.lift_jump",
            KeyConflictContext.IN_GAME, KeyModifier.NONE, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN,
            "key.categories.moreanimation");
    public static final KeyMapping TAIL_STEP = new KeyMapping("key.moreanimation.tail_step",
            KeyConflictContext.IN_GAME, KeyModifier.NONE, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_GRAVE_ACCENT,
            "key.categories.moreanimation");
    public static final KeyMapping HAIR_PULL = new KeyMapping("key.moreanimation.hair_pull",
            KeyConflictContext.IN_GAME, KeyModifier.NONE, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_APOSTROPHE,
            "key.categories.moreanimation");
    public static final KeyMapping HAND_GESTURE = new KeyMapping("key.moreanimation.hand_gesture",
            KeyConflictContext.IN_GAME, KeyModifier.NONE, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_BACKSLASH,
            "key.categories.moreanimation");
    public static final KeyMapping FACE_CAKE = new KeyMapping("key.moreanimation.face_cake", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_SEMICOLON, "key.categories.moreanimation");
    public static final KeyMapping GROOMING = new KeyMapping("key.moreanimation.grooming", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_PERIOD, "key.categories.moreanimation");
    public static final KeyMapping TAIL_INTERACTION = new KeyMapping(
            "key.moreanimation.tail_interaction",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_V,
            "key.categories.moreanimation");
    public static final KeyMapping FACE_INTERACTION = new KeyMapping(
            "key.moreanimation.face_interaction",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_COMMA,
            "key.categories.moreanimation");

    public static final KeyMapping TAIL_SNIFF = new KeyMapping(
            "key.moreanimation.tail_sniff", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R,
            "key.categories.moreanimation");



    private ClientKeyMappings() {
    }

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(BONE_HIT_DEBUG);
        event.register(ACTIVE_PUSH);
        event.register(ACTIVE_PULL);
        event.register(LIFT_JUMP);
        event.register(TAIL_STEP);
        event.register(HAND_GESTURE);
        event.register(HAIR_PULL);
        event.register(FACE_CAKE);
        event.register(GROOMING);
        event.register(TAIL_INTERACTION);
        event.register(TAIL_SNIFF);
        event.register(FACE_INTERACTION);
    }
}
