package com.github.JumDa5he.moreanimation.hand.client;

import com.github.JumDa5he.moreanimation.client.ClientKeyMappings;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.JumDa5he.moreanimation.compat.network.FlickRequestPacket;
import com.github.JumDa5he.moreanimation.compat.network.HandGesturePacket;
import com.github.JumDa5he.moreanimation.compat.network.HairPullPacket;
import com.github.JumDa5he.moreanimation.compat.network.HandMotionPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.hand.FlickSession;
import com.github.JumDa5he.moreanimation.hand.FlickTiming;
import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.github.JumDa5he.moreanimation.hand.HandPoses;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.github.JumDa5he.moreanimation.compat.network.FlickRequestPacket.Phase;

@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class HandClient {
    private static final Map<UUID, HandMotionPacket> POSES = new HashMap<>();
    private static Press press;
    private static int sequence;

    private record Press(InputConstants.Key key, MaidRef target, int sequence, int start) {
        void send(Phase phase) {
            PacketDistributor.sendToServer(new FlickRequestPacket(target, sequence, phase));
        }
    }

    private HandClient() {
    }

    public static void receive(HandMotionPacket packet) {
        if (Minecraft.getInstance().level == null) return;
        HandPairView.receive(packet);
        if (packet.motion() == HandMotion.IDLE) POSES.remove(packet.player());
        else POSES.put(packet.player(), packet);
    }

    static HandMotionPacket pose(Player player) {
        return POSES.get(player.getUUID());
    }

    static void choose(HandMotion gesture) {
        PacketDistributor.sendToServer(new HandGesturePacket(gesture));
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        input(InputConstants.getKey(event.getKey(), event.getScanCode()), event.getAction());
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        input(InputConstants.Type.MOUSE.getOrCreate(event.getButton()), event.getAction());
    }

    private static void input(InputConstants.Key key, int action) {
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null) return;
        if (action == GLFW.GLFW_RELEASE && press != null && key.equals(press.key)) {
            press.send(mc.screen == null && mc.isWindowActive() && !p.isUsingItem() && HandPoses.holding(p)
                    ? Phase.RELEASE : Phase.CANCEL);
            press = null;
            return;
        }
        if (action != GLFW.GLFW_PRESS || press != null || mc.screen != null || !HandPoses.holding(p)
                || !mc.isWindowActive()) return;
        if (ClientKeyMappings.HAIR_PULL.isActiveAndMatches(key)) {
            MaidRef target = mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof EntityMaid maid
                    ? new MaidRef(maid) : null;
            PacketDistributor.sendToServer(new HairPullPacket(target));
            return;
        }
        if (p.isUsingItem()) return;
        var pose = pose(p);
        if (pose != null && pose.motion() == HandMotion.FLICK) return;
        if (ClientKeyMappings.HAND_GESTURE.isActiveAndMatches(key)) {
            mc.setScreen(new GestureWheel(key));
        } else if (ClientKeyMappings.TAIL_STEP.isActiveAndMatches(key)) {
            // 主手持玉足时同一按键由踩尾交互接收。
            if (p.getMainHandItem().is(ModItems.JADE_FOOT.get())) return;
            if (!(mc.hitResult instanceof EntityHitResult result) || !(result.getEntity() instanceof EntityMaid maid)
                    || !FlickSession.inReach(p, maid) || !maid.isOwnedBy(p)) {
                p.displayClientMessage(Component.translatable("message.moreanimation.flick.target"), true);
                return;
            }
            press = new Press(key, new MaidRef(maid), ++sequence, p.tickCount);
            press.send(Phase.PRESS);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (press == null) return;
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.level == null) {
            press = null;
        } else if (!mc.isWindowActive() || mc.screen != null || p.isUsingItem() || !HandPoses.holding(p)
                || !FlickSession.inReach(p, press.target.resolve(mc.level))) {
            press.send(Phase.CANCEL);
            press = null;
        } else if ((p.tickCount - press.start) % 20 == 0) {
            // 起手被拒绝或服务器已中止时，不让仍按住的按键持续发送心跳。
            var state = pose(p);
            if (state != null && state.motion() == HandMotion.FLICK && state.heldTicks() == FlickTiming.CHARGING)
                press.send(Phase.KEEP);
        }
    }

    /** 到达蓄力姿势后再显示，点按时不闪提示。两条刻线对应揉额头和摔倒。 */
    @SubscribeEvent
    public static void charge(RenderGuiEvent.Post event) {
        if (press == null) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.options.hideGui) return;
        var state = pose(mc.player);
        if (state == null || state.motion() != HandMotion.FLICK || state.heldTicks() != FlickTiming.CHARGING) return;
        int ticks = (int) (mc.player.level().getGameTime() - state.start());
        if (ticks < FlickTiming.READY) return;
        var g = event.getGuiGraphics();
        int x = mc.getWindow().getGuiScaledWidth() / 2, y = mc.getWindow().getGuiScaledHeight() / 2 + 19;
        int color = ticks > 100 ? 0xffff8578 : ticks > 40 ? 0xffffca71 : 0xffffeedb;
        int width = Math.min(60, (int) ((ticks + event.getPartialTick().getGameTimeDeltaPartialTick(false)) * .6f));
        g.fill(x - 31, y - 1, x + 31, y + 4, 0xc0211720);
        g.fill(x - 30, y, x - 30 + width, y + 3, color);
        g.fill(x - 6, y - 1, x - 5, y + 4, 0xff98553b);
        g.fill(x + 29, y - 1, x + 30, y + 4, 0xff98553b);
        var label = Component.translatable("gui.moreanimation.hand.charge",
                Component.translatable("gui.moreanimation.hand." + FlickTiming.reaction(ticks)),
                ticks / 20 + "." + ticks % 20 / 2);
        g.drawCenteredString(mc.font, label, x, y + 7, color);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof Player player) {
            HandPairView.remove(player.getUUID());
            POSES.remove(player.getUUID());
            if (player == Minecraft.getInstance().player) press = null;
        }
    }

    private static void clear() {
        press = null;
        POSES.clear();
        HandPairView.clear();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) clear();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }
}
