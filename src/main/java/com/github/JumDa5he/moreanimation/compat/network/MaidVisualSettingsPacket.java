package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

public record MaidVisualSettingsPacket(MaidRef target, boolean lowHealthFoxForm, int formMode) implements MaidSnapshot {
    public static final Type<MaidVisualSettingsPacket> TYPE = new Type<>(ModResources.id("maid_visual_settings"));
    public static final StreamCodec<FriendlyByteBuf, MaidVisualSettingsPacket> STREAM_CODEC =
            StreamCodec.ofMember(MaidVisualSettingsPacket::encode, MaidVisualSettingsPacket::new);

    @Override
    public Type<MaidVisualSettingsPacket> type() {
        return TYPE;
    }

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
