package com.github.JumDa5he.moreanimation.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * 每个界面只归还自己的会话。切换别的界面时不递归调用 setScreen。
 */
abstract class MaidInteractionScreen extends Screen {
    private final UUID token;
    private final Consumer<UUID> release;
    private boolean closed;

    protected MaidInteractionScreen(Component title, UUID token, Consumer<UUID> release) {
        super(title);
        this.token = token;
        this.release = release;
    }

    final void closeFromServer() {
        if (closed) return;
        closed = true;
        if (minecraft != null && minecraft.screen == this) minecraft.setScreen(null);
    }

    @Override
    public final void removed() {
        if (!closed) {
            closed = true;
            release.accept(token);
        }
        super.removed();
    }

    @Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int x, int y, float partialTick) {
        // 留出完整世界画面，避免 1.21 默认背景遮挡实时命中点。
    }

    @Override
    public final boolean isPauseScreen() {
        return false;
    }
}
