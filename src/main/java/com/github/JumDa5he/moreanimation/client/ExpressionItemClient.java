package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.gui.ExpressionScreen;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;

public final class ExpressionItemClient {
    private ExpressionItemClient() {
    }

    public static void open(EntityMaid maid) {
        Minecraft.getInstance().setScreen(new ExpressionScreen(maid));
    }
}
