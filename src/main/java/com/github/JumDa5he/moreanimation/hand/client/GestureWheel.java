package com.github.JumDa5he.moreanimation.hand.client;

import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.github.JumDa5he.moreanimation.hand.HandPoses;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/** 按住划选后松开，或点按打开再点击。中间复位，右键和退出键取消。 */
public final class GestureWheel extends Screen {
    private static final String PREFIX = "gui.moreanimation.hand.";
    private static final int COUNT = HandMotion.GESTURES.size();
    private static final double SLICE = Math.PI * 2 / COUNT;
    private final InputConstants.Key opener;
    private int hovered = -1;
    private int radius;

    GestureWheel(InputConstants.Key opener) {
        super(Component.translatable(PREFIX + "title"));
        this.opener = opener;
    }

    @Override
    protected void init() {
        radius = Math.max(1, Math.min(134, Math.min(width / 2 - 10, height / 2 - 26)));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (minecraft.player == null || !HandPoses.holding(minecraft.player)) onClose();
    }

    private int slot(double x, double y) {
        double dx = x - width / 2, dy = y - height / 2;
        if (dx * dx + dy * dy <= radius * radius * .116) return -1;
        return Math.floorMod((int) Math.floor((Math.atan2(dy, dx) + Math.PI / 2) / SLICE + .5), COUNT);
    }

    private void select(int index) {
        if (minecraft.player != null && HandPoses.holding(minecraft.player)) {
            var pick = index < 0 ? HandMotion.IDLE : HandMotion.GESTURES.get(index);
            if (pick.paired() && !HandPoses.both(minecraft.player)) {
                hovered = index;
                minecraft.player.displayClientMessage(Component.translatable(PREFIX + "need_both"), true);
                return;
            }
            HandClient.choose(pick);
        }
        onClose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) select(slot(mouseX, mouseY));
        else onClose();
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (opener.equals(InputConstants.Type.MOUSE.getOrCreate(button)) && slot(x, y) >= 0) select(slot(x, y));
        return true;
    }

    @Override
    public boolean keyPressed(int code, int scan, int modifiers) {
        if (code >= GLFW.GLFW_KEY_1 && code < GLFW.GLFW_KEY_1 + COUNT) {
            select(code - GLFW.GLFW_KEY_1);
            return true;
        }
        if (code == GLFW.GLFW_KEY_0) {
            select(-1);
            return true;
        }
        return super.keyPressed(code, scan, modifiers);
    }

    @Override
    public boolean keyReleased(int code, int scan, int modifiers) {
        if (opener.equals(InputConstants.getKey(code, scan)) && hovered >= 0) select(hovered);
        return true;
    }

    private void centered(GuiGraphics g, Component text, int x, int y, float maxWidth, int color) {
        float scale = Math.min(1f, maxWidth / Math.max(1, font.width(text)));
        g.pose().pushPose();
        try {
            g.pose().translate(x, y, 0);
            g.pose().scale(scale, scale, 1);
            g.drawCenteredString(font, text, 0, -4, color);
        } finally {
            g.pose().popPose();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        var player = minecraft.player;
        if (player == null) return;
        boolean both = HandPoses.both(player);
        boolean left = (player.getMainArm() == HumanoidArm.LEFT) == (HandPoses.preferred(player) == InteractionHand.MAIN_HAND);
        int cx = width / 2, cy = height / 2;
        hovered = slot(mouseX, mouseY);
        var pick = hovered < 0 ? HandMotion.IDLE : HandMotion.GESTURES.get(hovered);
        boolean locked = pick.paired() && !both;
        g.fill(0, 0, width, height, 0x50201521);
        var vertices = g.bufferSource().getBuffer(RenderType.gui());
        var matrix = g.pose().last().pose();
        float center = radius * .34f;
        arc(vertices, matrix, cx, cy, 0, center - 1, 0, Math.PI * 2, hovered < 0 ? 0xff783a38 : 0xf5201820);
        for (int i = 0; i < COUNT; i++) {
            var motion = HandMotion.GESTURES.get(i);
            double from = (i - .5) * SLICE - Math.PI / 2 + .012, to = from + SLICE - .024;
            boolean hot = i == hovered, disabled = motion.paired() && !both;
            float edge = radius + (hot ? 3 : 0);
            int fill = disabled ? 0xe7191820 : hot ? 0xf87b3c37 : motion.paired() ? 0xf1422742 : 0xed231d28;
            int accent = disabled ? 0xff615766 : hot ? 0xffffd580 : motion.paired() ? 0xffec98c1 : 0xffad7c61;
            arc(vertices, matrix, cx, cy, center + 1, edge, from, to, fill);
            arc(vertices, matrix, cx, cy, edge - (hot ? 3 : 1), edge, from, to, accent);
            arc(vertices, matrix, cx, cy, center + 1, center + 2, from, to, accent);
        }
        g.flush();
        for (int i = 0; i < COUNT; i++) {
            double angle = i * SLICE - Math.PI / 2;
            float x = (float) Math.cos(angle) * radius, y = (float) Math.sin(angle) * radius;
            var motion = HandMotion.GESTURES.get(i);
            HandRenderer.icon(g, motion, cx + x * .62f, cy + y * .62f, radius * (i == hovered ? .326f : .297f), left);
        }
        g.flush();
        for (int i = 0; i < COUNT; i++) {
            double angle = i * SLICE - Math.PI / 2;
            int x = cx + (int) Math.round(Math.cos(angle) * radius * .87);
            int y = cy + (int) Math.round(Math.sin(angle) * radius * .87);
            var motion = HandMotion.GESTURES.get(i);
            centered(g, Component.literal(Integer.toString(i + 1)), x, y, radius * .25f,
                    motion.paired() && !both ? 0xff9e919f : i == hovered ? 0xffffe59c : 0xffffeee2);
        }
        centered(g, Component.translatable(PREFIX + (hovered < 0 ? "reset" : pick.clip)), cx, cy - 5,
                center * 1.76f, locked ? 0xffc6b9c4 : 0xffffdcac);
        String mode = hovered < 0 ? "center" : pick.paired() ? "double" : left ? "left" : "right";
        centered(g, Component.translatable(PREFIX + mode), cx, cy + 6, center * 1.5f, 0xffe3b9bf);
        centered(g, title, cx, cy - radius - 14, width - 16, 0xffffdeb3);
        String hint = locked ? "need_both" : pick == HandMotion.HEART ? "invite" : "hint";
        centered(g, Component.translatable(PREFIX + hint), cx, cy + radius + 14, width - 16,
                locked ? 0xffffa49b : 0xfff6e2d7);
    }

    private static void arc(VertexConsumer out, Matrix4f matrix, float x, float y, float inner, float outer,
                            double from, double to, int color) {
        int pieces = (int) Math.ceil((to - from) * 19);
        float c = (float) Math.cos(from), s = (float) Math.sin(from);
        for (int i = 1; i <= pieces; i++) {
            double angle = from + (to - from) * i / pieces;
            float nextC = (float) Math.cos(angle), nextS = (float) Math.sin(angle);
            out.vertex(matrix, x + c * inner, y + s * inner, 0).color(color).endVertex();
            out.vertex(matrix, x + nextC * inner, y + nextS * inner, 0).color(color).endVertex();
            out.vertex(matrix, x + nextC * outer, y + nextS * outer, 0).color(color).endVertex();
            out.vertex(matrix, x + c * outer, y + s * outer, 0).color(color).endVertex();
            c = nextC;
            s = nextS;
        }
    }
}
