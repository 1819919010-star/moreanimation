package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker;
import com.github.JumDa5he.moreanimation.compat.network.EarPullTriggerPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.compat.network.TailPullTriggerPacket;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.UUID;

/**
 * 精确耳尾优先。无法采到可见部位时保留按实体头身分区的老操作。
 */
@Mod.EventBusSubscriber(value = Dist.CLIENT, modid = "moreanimation")
public final class TailPullClickHandler {
    private static long lastPress = -10, lastKeepAlive;
    private static MaidRef held;
    private static UUID gesture;

    private TailPullClickHandler() {
    }

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Post event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        Minecraft mc = Minecraft.getInstance();
        if (event.getAction() == GLFW.GLFW_RELEASE) {
            release(mc);
            return;
        }
        if (event.getAction() != GLFW.GLFW_PRESS || mc.screen != null || mc.player == null || mc.level == null
                || !mc.options.keyShift.isDown() || !mc.player.getMainHandItem().isEmpty() || held != null) return;
        long tick = mc.level.getGameTime();
        if (tick >= lastPress && tick - lastPress < 10) return;

        var precise = BoneHitPicker.pick(mc.player, mc.getFrameTime());
        var entity = mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof EntityMaid maid ? maid : null;
        EntityMaid target;
        boolean ear;
        int side = 0;
        if (precise != null && (entity == null || entity == precise.maid())
                && (precise.region().appendage() || precise.region() == HitRegion.HEAD)) {
            target = precise.maid();
            ear = precise.region() != HitRegion.TAIL;
            if (precise.region() == HitRegion.EAR_LEFT) side = -1;
            if (precise.region() == HitRegion.EAR_RIGHT) side = 1;
        } else if (entity != null) {
            target = entity;
            ear = mc.hitResult.getLocation().y >= target.getY() + target.getBbHeight() * .6;
        } else return;

        lastPress = tick;
        var ref = new MaidRef(target);
        if (ear) {
            held = ref;
            lastKeepAlive = tick;
            gesture = UUID.randomUUID();
            MoreAnimationNetwork.CHANNEL.sendToServer(new EarPullTriggerPacket(ref, gesture, EarPullTriggerPacket.MODE_START, side));
        } else MoreAnimationNetwork.CHANNEL.sendToServer(new TailPullTriggerPacket(ref));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || held == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || held.resolve(mc.level) == null || mc.screen != null
                || !mc.options.keyAttack.isDown() || !mc.options.keyShift.isDown() || !mc.player.getMainHandItem().isEmpty()) {
            release(mc);
            return;
        }
        long tick = mc.level.getGameTime();
        if (tick - lastKeepAlive < 5) return;
        lastKeepAlive = tick;
        MoreAnimationNetwork.CHANNEL.sendToServer(new EarPullTriggerPacket(held, gesture, EarPullTriggerPacket.MODE_KEEP, 0));
    }

    private static void release(Minecraft mc) {
        if (held != null && mc.getConnection() != null && held.resolve(mc.level) != null) {
            MoreAnimationNetwork.CHANNEL.sendToServer(new EarPullTriggerPacket(held, gesture, EarPullTriggerPacket.MODE_END, 0));
        }
        held = null;
        gesture = null;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        held = null;
        gesture = null;
        lastPress = -10;
    }
}
