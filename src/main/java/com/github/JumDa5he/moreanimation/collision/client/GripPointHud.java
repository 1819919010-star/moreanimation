package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.client.ActivePushPullInput;
import com.github.JumDa5he.moreanimation.collision.GripReach;
import com.github.JumDa5he.moreanimation.collision.GripViewConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector4f;

import java.util.UUID;

/** 在真实受力点上画小型空心标记。使用当帧投影，兼容视场角变化、走路晃动及界面缩放。 */
@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT)
public final class GripPointHud {
    private static final Vector4f POINT = new Vector4f();
    private static UUID session;

    private GripPointHud() {}

    @SubscribeEvent
    public static void project(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        session = null;
        var f = ActivePushPullInput.debugFrame();
        if (f == null || !f.pull() || f.ended() || f.traction().extension() < .25f
                || BoneHitDebug.enabled() || !GripViewConfig.MARKER.get()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.isWindowActive() || mc.screen != null
                || mc.options.hideGui || !mc.options.getCameraType().isFirstPerson()
                || event.getCamera().getEntity() != mc.player || !mc.player.getUUID().equals(f.source())
                || !(mc.level.getEntity(f.targetId()) instanceof EntityMaid maid)
                || !maid.getUUID().equals(f.target())) return;
        var p = BoneHitPicker.visibleAnchor(maid, f.region(), f.bone(), f.local());
        var eye = event.getCamera().getPosition();
        if (p == null || eye.distanceToSqr(mc.player.getEyePosition(event.getPartialTick())) > .25
                || GripProjection.blocked(mc.player, eye, p)) return;
        var relative = p.subtract(eye);
        POINT.set((float)relative.x, (float)relative.y, (float)relative.z, 1);
        event.getPoseStack().last().pose().transform(POINT);
        event.getProjectionMatrix().transform(POINT);
        if (POINT.w > .05f && POINT.isFinite() && Math.abs(POINT.z) <= POINT.w) session = f.sessionId();
    }

    @SubscribeEvent
    public static void draw(RenderGuiEvent.Post event) {
        double reach = ActivePushPullInput.visibleReach();
        if (reach > 0 && GripViewConfig.MARKER.get()) {
            var mc = Minecraft.getInstance();
            if (!mc.options.hideGui && mc.screen == null && mc.isWindowActive()) {
                var gui = event.getGuiGraphics();
                var label = net.minecraft.network.chat.Component.translatable("hud.moreanimation.grip_reach",
                        String.format(java.util.Locale.ROOT, "%.1f", reach));
                // 在画面右侧短暂标示档位，避免拉远时文字恰好盖住手或脸。
                int width = mc.font.width(label);
                int x = gui.guiWidth() - width - 10, y = gui.guiHeight() * 2 / 3;
                gui.fill(x - 4, y - 3, x + width + 4, y + 13, 0x880E141C);
                gui.drawString(mc.font, label, x, y, 0xFFFFF4D1);
                double near = GripReach.radius(GripReach.NEAR), far = GripReach.radius(GripReach.FAR);
                int position = x + (int)Math.round((width - 2) * (reach - near) / (far - near));
                gui.fill(x, y + 10, x + width, y + 11, 0x997F8587);
                gui.fill(position, y + 9, position + 2, y + 12, 0xFFFFEAB4);
            }
        }
        if (session == null) return;
        var id = session;
        session = null;
        var f = ActivePushPullInput.debugFrame();
        if (f == null || !id.equals(f.sessionId())) return;
        var g = event.getGuiGraphics();
        int w = g.guiWidth(), h = g.guiHeight();
        int x = Math.round((1 + POINT.x / POINT.w) * w * .5f);
        int y = Math.round((1 - POINT.y / POINT.w) * h * .5f);
        if (x < 5 || x >= w - 5 || y < 5 || y >= h - 5) return;
        int dx = x - w / 2, dy = y - h / 2;
        if (dx*dx + dy*dy < 121) return;
        int color = f.traction().carrying() ? 0xEAFFF4D1 : 0xA8FFFFFF;
        ring(g, x, y + 1, 0x801A2029);
        ring(g, x, y, color);
    }

    private static void ring(GuiGraphics g, int x, int y, int color) {
        g.fill(x - 1, y - 3, x + 2, y - 2, color);
        g.fill(x - 1, y + 3, x + 2, y + 4, color);
        g.fill(x - 3, y - 1, x - 2, y + 2, color);
        g.fill(x + 3, y - 1, x + 4, y + 2, color);
    }
}
