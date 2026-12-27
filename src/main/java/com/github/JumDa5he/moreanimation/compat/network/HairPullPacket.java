package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.event.EarPullEvent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;

/** 只上报一次按键。松手由服务端查找玩家自己的会话，视线移开后也能松手。 */
public record HairPullPacket(@Nullable MaidRef target) implements ServerCommand {
    public HairPullPacket(FriendlyByteBuf buf) {
        this(buf.<MaidRef>readNullable(MaidRef::new));
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeNullable(target, (buffer, ref) -> ref.encode(buffer));
    }

    @Override
    public void apply(ServerPlayer player) {
        EarPullEvent.toggleHair(player, target == null ? null : target.resolve(player.serverLevel()));
    }
}
