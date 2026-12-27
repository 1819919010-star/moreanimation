package com.github.JumDa5he.moreanimation.groom;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * 指针只预览目标角度，实体始终使用服务端通过碰撞检查的角度。
 */
public final class GroomingRotationDial extends AbstractWidget {
    private final GroomingScreen screen;
    private boolean dragging;
    private float preview;
    private long redUntil;
    private static final int RADIUS = 25;

    GroomingRotationDial(int x, int y, GroomingScreen screen) {
        super(x, y, 142, 72, Component.translatable("screen.moreanimation.groom.rotation"));
        this.screen = screen;
    }

    public void cancelDrag() {
        if (dragging) {
            dragging = false;
            GroomingClient.endRotation();
        }
    }

    public void rejected() {
        redUntil = Util.getMillis() + 600;
    }

    private int cx() {
        return getX() + 40;
    }

    private int cy() {
        return getY() + 38;
    }

    private void target(double x, double y) {
        double angle = Math.toDegrees(Math.atan2(x - cx(), cy() - y));
        preview = (float) ((Math.round(angle / 5) * 5 % 360 + 360) % 360);
        GroomingClient.rotationTarget(preview);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (!visible || !active || !isMouseOver(x, y) || button != 0) return false;
        double r = Math.hypot(x - cx(), y - cy());
        if (r < RADIUS - 12 || r > RADIUS + 12) return true;
        var s = GroomingClient.own();
        if (s == null || s.phase() != 2 || GroomingClient.inputBlocked()) return true;
        screen.brushing = false;
        dragging = true;
        GroomingClient.beginRotation();
        target(x, y);
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (!visible || !active || !dragging || button != 0) return false;
        target(x, y);
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (!visible || !active || !dragging || button != 0) return false;
        target(x, y);
        dragging = false;
        GroomingClient.endRotation();
        return true;
    }

    private static void line(GuiGraphics g, int x, int y, int xx, int yy, int color) {
        int n = Math.max(Math.abs(xx - x), Math.abs(yy - y));
        for (int i = 0; i <= n; i++) {
            int px = n == 0 ? x : x + (xx - x) * i / n, py = n == 0 ? y : y + (yy - y) * i / n;
            g.fill(px, py, px + 2, py + 2, color);
        }
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
        var mc = Minecraft.getInstance();
        var s = GroomingClient.own();
        float angle = dragging ? preview : s == null ? 0 : s.rotation();
        int color = Util.getMillis() < redUntil ? 0xFFFF6666 : dragging ? 0xFFFFD166 : 0xFF88DDDD;
        g.fill(getX() - 4, getY() - 2, getX() + width + 4, getY() + height, 0x99303030);
        g.drawString(mc.font, getMessage(), getX(), getY(), 0xFFFFFF, true);
        for (int a = 0; a < 360; a += 5) {
            double r = Math.toRadians(a), b = Math.toRadians(a + 5);
            line(g, cx() + (int) (Math.sin(r) * RADIUS), cy() - (int) (Math.cos(r) * RADIUS), cx() + (int) (Math.sin(b) * RADIUS), cy() - (int) (Math.cos(b) * RADIUS), color);
        }
        double r = Math.toRadians(angle);
        int x = cx() + (int) (Math.sin(r) * RADIUS), y = cy() - (int) (Math.cos(r) * RADIUS);
        line(g, cx(), cy(), x, y, color);
        g.fill(x - 3, y - 3, x + 4, y + 4, color);
        g.drawString(mc.font, "0", cx() - 2, cy() - RADIUS - 8, 0xFFFFFF, false);
        g.drawString(mc.font, "90", cx() + RADIUS + 3, cy() - 4, 0xFFFFFF, false);
        g.drawString(mc.font, "180", cx() - 8, cy() + RADIUS + 2, 0xFFFFFF, false);
        g.drawString(mc.font, "270", cx() - RADIUS - 18, cy() - 4, 0xFFFFFF, false);
        g.drawString(mc.font, Component.translatable("screen.moreanimation.groom.rotation_angle", Math.round(angle)), getX() + 102, cy() - 4, color, true);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        defaultButtonNarrationText(out);
    }
}
