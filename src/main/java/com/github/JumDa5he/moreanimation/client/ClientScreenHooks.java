package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.gui.ExpressionScreen;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;

public final class ClientScreenHooks {
    private ClientScreenHooks() {
    }

    public static void openExpressionScreen(int maidId) {
        var mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getEntity(maidId) instanceof EntityMaid maid) {
            mc.setScreen(new ExpressionScreen(maid));
        }
    }
}
