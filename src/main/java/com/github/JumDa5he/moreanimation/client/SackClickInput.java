package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackFootprint;
import com.github.JumDa5he.moreanimation.sack.SackPhysics;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid=MoreAnimation.MOD_ID, value=Dist.CLIENT)
public final class SackClickInput {
    private static boolean held;
    private SackClickInput() {}

    @SubscribeEvent
    public static void click(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        var mc = Minecraft.getInstance();
        if (held) {
            event.setSwingHand(false);
            event.setCanceled(true);
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND || mc.player == null) return;
        if (mc.gameMode != null && mc.player.getMainHandItem().isEmpty() && mc.player.getOffhandItem().isEmpty()) {
            var hit = SackFootprint.pick(mc.player,mc.getTimer().getGameTimeDeltaPartialTick(false),mc.player.entityInteractionRange());
            if (hit != null && SackPhysics.of(hit.maid()).phase() == SackPhysics.Phase.LYING
                    && (!(mc.hitResult instanceof EntityHitResult original) || original.getEntity() != hit.maid())) {
                held = true;
                event.setCanceled(true);
                event.setSwingHand(false);
                mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Rot(
                        mc.player.getYRot(),mc.player.getXRot(),mc.player.onGround()));
                mc.gameMode.interact(mc.player,hit.maid(),InteractionHand.MAIN_HAND);
                return;
            }
        }
        if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof EntityMaid maid) {
            var main = mc.player.getMainHandItem();
            held = main.is(ModItems.MAID_SACK.get()) || (MaidSackState.of(maid).active()
                    && main.isEmpty() && mc.player.getOffhandItem().isEmpty());
        } else if (mc.player.getMainHandItem().is(ModItems.FILLED_MAID_SACK.get())) {
            held = true;
        }
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        if (event.getAction() == GLFW.GLFW_RELEASE && Minecraft.getInstance().options.keyUse.matchesMouse(event.getButton())) held = false;
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (event.getAction() == GLFW.GLFW_RELEASE && Minecraft.getInstance().options.keyUse.matches(event.getKey(), event.getScanCode())) held = false;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (held) {
            var mc = Minecraft.getInstance();
            if (mc.level == null || mc.screen != null || !mc.options.keyUse.isDown()) held = false;
        }
    }
}
