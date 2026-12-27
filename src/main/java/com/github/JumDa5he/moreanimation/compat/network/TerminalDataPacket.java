package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.client.gui.ExpressionScreen;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.LinkedHashMap;
import java.util.Map;

public record TerminalDataPacket(MaidRef target, Map<String, Integer> masks, boolean injuredAuto,
                                 boolean autoPet, boolean autoHug, boolean randomSleepPose, int formMode)
        implements MaidSnapshot {
    public static final Type<TerminalDataPacket> TYPE = new Type<>(ModResources.id("terminal_data"));
    public static final StreamCodec<FriendlyByteBuf, TerminalDataPacket> STREAM_CODEC =
            StreamCodec.ofMember(TerminalDataPacket::encode, TerminalDataPacket::new);

    @Override
    public Type<TerminalDataPacket> type() {
        return TYPE;
    }

    public TerminalDataPacket {
        masks = Map.copyOf(masks);
    }

    public TerminalDataPacket(EntityMaid maid) {
        this(new MaidRef(maid), preferences(maid), MaidAnimationData.injuredAuto(maid), MaidAnimationData.autoPet(maid),
                MaidAnimationData.autoHug(maid), MaidAnimationData.randomSleepPose(maid), MaidAnimationData.formMode(maid));
    }

    private static Map<String, Integer> preferences(EntityMaid maid) {
        Map<String, Integer> selected = new LinkedHashMap<>();
        ActionCatalog.POOLS.forEach((category, actions) -> {
            int mask = 0;
            for (int i = 0; i < actions.size(); i++) {
                if (MaidAnimationData.isEnabled(maid, category, actions.get(i))) mask |= 1 << i;
            }
            selected.put(category, mask);
        });
        return selected;
    }

    public TerminalDataPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), readMasks(buf), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt());
    }

    private static Map<String, Integer> readMasks(FriendlyByteBuf buf) {
        Map<String, Integer> selected = new LinkedHashMap<>();
        for (String category : ActionCatalog.POOLS.keySet()) selected.put(category, buf.readVarInt());
        return selected;
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        for (String category : ActionCatalog.POOLS.keySet()) buf.writeVarInt(masks.getOrDefault(category, 0));
        buf.writeBoolean(injuredAuto);
        buf.writeBoolean(autoPet);
        buf.writeBoolean(autoHug);
        buf.writeBoolean(randomSleepPose);
        buf.writeVarInt(formMode);
    }

    @Override
    public void apply(EntityMaid maid) {
        if (Minecraft.getInstance().screen instanceof ExpressionScreen screen && screen.targets(target)) {
            screen.receiveData(masks, injuredAuto, autoPet, autoHug, randomSleepPose, formMode);
        }
    }
}
