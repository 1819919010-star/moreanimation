package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;

public record MaidVisualSettingsPacket(MaidRef target, boolean lowHealthFoxForm, int formMode) implements MaidSnapshot {
    public MaidVisualSettingsPacket(EntityMaid maid) {
        this(new MaidRef(maid), MaidAnimationData.foxFormEnabled(maid), MaidAnimationData.formMode(maid));
    }

    public MaidVisualSettingsPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), buf.readBoolean(), buf.readVarInt());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        buf.writeBoolean(lowHealthFoxForm);
        buf.writeVarInt(formMode);
    }

    @Override
    public void apply(EntityMaid maid) {
        MaidAnimationData.setFoxFormEnabledLocal(maid, lowHealthFoxForm);
        MaidAnimationData.setFormModeLocal(maid, formMode);
    }
}
