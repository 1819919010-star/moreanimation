package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.hand.client.HandPairView;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.EquipmentSlot;

import java.util.ArrayDeque;

/**
 * 每次玩家绘制独立持有手臂快照。重入时也给没有牵手的内层绘制保留位置。
 */
public final class PlayerArmPass {
    private static final ArrayDeque<PlayerArmPass> OPEN = new ArrayDeque<>();
    private final AbstractClientPlayer player;
    private final PlayerModel<?> skin;
    private StandingHandView.Draw draw;
    private boolean hidden;
    private StepLegView step;

    private PlayerArmPass(AbstractClientPlayer player, PlayerModel<?> skin) {
        this.player = player;
        this.skin = skin;
    }

    public static void begin(AbstractClientPlayer player, PlayerModel<?> skin) {
        if (OPEN.isEmpty() && StandingHandClient.state(player.getUUID()) == null && !TailStepClient.stepping(player)
                && !HandPairView.active(player)) return;
        OPEN.push(new PlayerArmPass(player, skin));
    }

    public static void hide(AbstractClientPlayer player, PoseStack stack, float partial) {
        var pass = OPEN.peek();
        if (pass == null || pass.player != player || pass.draw != null || pass.step != null) return;
        pass.step = StepLegView.prepare(player, pass.skin, stack, partial);
        pass.draw = StandingHandView.third(player, pass.skin, stack, partial);
        if (pass.draw == null) return;
        pass.hidden = true;
        pass.draw.arms(pass.skin, false);
    }

    public static void render(AbstractClientPlayer player, PoseStack stack, MultiBufferSource buffers, int light) {
        var pass = OPEN.peek();
        if (pass == null || pass.player != player) return;
        if (pass.step != null) pass.step.draw(stack, buffers, light);
        if (!pass.hidden) return;
        pass.show();
        pass.draw.draw(stack, buffers, light);
        if (!player.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) pass.draw.fitArmor(pass.skin);
    }

    public static void finish(AbstractClientPlayer player) {
        if (!OPEN.isEmpty() && OPEN.peek().player == player) OPEN.pop().restore();
    }

    public static void endFrame() {
        while (!OPEN.isEmpty()) OPEN.pop().restore();
    }

    private void show() {
        if (!hidden) return;
        draw.arms(skin, true);
        hidden = false;
    }

    private void restore() {
        if (step != null) step.restore();
        if (draw == null) return;
        show();
        draw.restoreArmor(skin);
    }
}
