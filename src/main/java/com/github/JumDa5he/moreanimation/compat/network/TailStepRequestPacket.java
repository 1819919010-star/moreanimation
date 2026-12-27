package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.compat.event.TailStepEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

public record TailStepRequestPacket(MaidRef target, ActivePushPullTarget.Claim claim, boolean left) implements MaidCommand {
    public TailStepRequestPacket(FriendlyByteBuf buf) {
        this(new MaidRef(buf), ActivePushPullRequestPacket.readClaim(buf), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        target.encode(buf);
        ActivePushPullRequestPacket.writeClaim(buf, claim);
        buf.writeBoolean(left);
    }

    public boolean wellFormed() {
        return claim.region() == HitRegion.TAIL;
    }

    public void apply(ServerPlayer player, EntityMaid maid) {
        TailStepEvent.start(player, maid, claim, left);
    }
}
