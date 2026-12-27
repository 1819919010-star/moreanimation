package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.client.ActivePushPullInput;
import com.github.JumDa5he.moreanimation.collision.GripReach;
import com.github.JumDa5he.moreanimation.collision.GripViewConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.UUID;

/** 在真实受力点上画小型空心标记。使用当帧投影，兼容视场角变化、走路晃动及界面缩放。 */
@EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT)
public final class GripPointHud {
    private static final Vector4f POINT = new Vector4f();
    private static UUID session;
    private static Component distance;
    private static double lastReach;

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
        if (p == null || eye.distanceToSqr(mc.player.getEyePosition(event.getPartialTick().getGameTimeDeltaPartialTick(false))) > .25
                || GripProjection.blocked(mc.player, eye, p)) return;
        POINT.set((float) (p.x - eye.x), (float) (p.y - eye.y), (float) (p.z - eye.z), 1);
        // 1.21 将相机旋转单独保存在模型视图矩阵中。
        event.getModelViewMatrix().transform(POINT);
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
                // 仅在换档时生成数字，切换语言后可翻译组件会重新解析。
                if (distance == null || reach != lastReach) {
                    distance = Component.translatable("hud.moreanimation.grip_reach",
                            String.format(java.util.Locale.ROOT, "%.1f", reach));
                    lastReach = reach;
                }
                var label = distance.getVisualOrderText();
                // 在画面右侧短暂标示档位，避免拉远时文字恰好盖住手或脸。
                int width = mc.font.width(label);
                int x = gui.guiWidth() - width - 10, y = gui.guiHeight() * 2 / 3;
                gui.fill(x - 4, y - 3, x + width + 4, y + 13, 0x880E141C);
                gui.drawString(mc.font, label, x, y, 0xFFFFF4D1);
                double near = GripReach.radius(GripReach.NEAR), far = GripReach.radius(GripReach.FAR);
                int position = x + (int)Math.round((width - 2) * (reach - near) / (far - near));
                var buffer = gui.bufferSource().getBuffer(RenderType.gui());
                var pose = gui.pose().last().pose();
                rect(buffer, pose, x, y + 10, x + width, y + 11, 0x997F8587);
                rect(buffer, pose, position, y + 9, position + 2, y + 12, 0xFFFFEAB4);
                gui.flush();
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
        // 原版 fill 会逐个提交。阴影与标记共用当前界面变换和材质，按原顺序一次提交八个矩形。
        var buffer = g.bufferSource().getBuffer(RenderType.gui());
        var pose = g.pose().last().pose();
        ring(buffer, pose, x, y + 1, 0x801A2029);
        ring(buffer, pose, x, y, color);
        g.flush();
    }

    private static void ring(VertexConsumer buffer, Matrix4f matrix, int x, int y, int color) {
        rect(buffer, matrix, x - 1, y - 3, x + 2, y - 2, color);
        rect(buffer, matrix, x - 1, y + 3, x + 2, y + 4, color);
        rect(buffer, matrix, x - 3, y - 1, x - 2, y + 2, color);
        rect(buffer, matrix, x + 3, y - 1, x + 4, y + 2, color);
    }

    private static void rect(VertexConsumer buffer, Matrix4f pose, int left, int top, int right, int bottom, int color) {
        buffer.addVertex(pose, right, bottom, 0).setColor(color);
        buffer.addVertex(pose, right, top, 0).setColor(color);
        buffer.addVertex(pose, left, top, 0).setColor(color);
        buffer.addVertex(pose, left, bottom, 0).setColor(color);
    }
}
