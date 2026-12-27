package com.github.JumDa5he.moreanimation.compat.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 供旧版联动使用，参见 {@link LegacyInteractionFlag}。
 */
public class EarPullSyncPacket extends LegacyInteractionFlag {
    private final int side;

    public EarPullSyncPacket(int entityId, boolean active, int side) {
        super("moreanimation_earpull", entityId, active);
        this.side = side;
    }

    public EarPullSyncPacket(FriendlyByteBuf buffer) {
        this(buffer.readInt(), buffer.readBoolean(), buffer.readInt());
    }

    public void encode(FriendlyByteBuf buffer) {
        encodeFlag(buffer);
        buffer.writeInt(side);
    }

    @Override
    void apply(EntityMaid maid) {
        super.apply(maid);
        maid.getPersistentData().putInt("moreanimation_earpull_side", side);
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        deliverFlag(context);
    }
}
