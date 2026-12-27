package com.github.JumDa5he.moreanimation.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.UUID;

public final class FaceInteractionScreen extends MaidInteractionScreen {
    private boolean showHitZones;

    public FaceInteractionScreen(UUID token) {
        super(Component.translatable("gui.moreanimation.face_interaction"), token, FaceInteractionState::screenRemoved);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        FaceInteractionState.updatePointer(mouseX, mouseY);
        if (showHitZones) FaceHitProjection.drawDebug(graphics);
        FaceInteractionState.HoverZone zone = FaceInteractionState.hoverZone();
        if (zone != FaceInteractionState.HoverZone.NONE) {
            int color = FaceInteractionState.hoveredHitZone().eye() ? 0xFFFF7777
                    : FaceInteractionState.isGrabbed() ? 0xFFE8B45A
                    : zone == FaceInteractionState.HoverZone.FACE ? 0xCCFFFFFF : 0xCC78D8FF;
            graphics.fill(mouseX - 2, mouseY - 2, mouseX + 3, mouseY + 3, color);
        }
        graphics.drawCenteredString(font, Component.translatable("gui.moreanimation.face_interaction.hint", ClientKeyMappings.FACE_INTERACTION.getTranslatedKeyMessage()),
                width / 2, height - 28, 0xFFFFFFFF);
        SlapComboHud.render(graphics, font, width, height);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && FaceInteractionState.beginGrab(mouseX, mouseY)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && FaceInteractionState.isPointerDown()) {
            FaceInteractionState.updatePointer(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && FaceInteractionState.isPointerDown()) {
            FaceInteractionState.releasePointer(mouseX, mouseY);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_F8) {
            showHitZones = !showHitZones;
            return true;
        }
        if (ClientKeyMappings.FACE_INTERACTION.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

}
