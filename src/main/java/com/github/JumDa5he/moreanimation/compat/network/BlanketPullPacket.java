package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.sleepblanket.BlanketFold;
import com.github.JumDa5he.moreanimation.sleepblanket.SleepBlanketEntity;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** 按下才传被面命中点。后续只传相对本次抓取的位移，不能写入任意四角状态。 */
public record BlanketPullPacket(int entity, int session, Action action, int grip, int amount,
                                Vec3 hit) implements ServerCommand {
    public static final Type<BlanketPullPacket> TYPE = new Type<>(ModResources.id("blanket_pull"));
    public static final StreamCodec<FriendlyByteBuf, BlanketPullPacket> STREAM_CODEC =
            StreamCodec.ofMember(BlanketPullPacket::encode, BlanketPullPacket::new);

    @Override
    public Type<BlanketPullPacket> type() {
        return TYPE;
    }

    public enum Action { GRAB, MOVE, RELEASE, FLIP, COVER }

    public BlanketPullPacket(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readVarInt(), buf.readEnum(Action.class), buf.readUnsignedShort(),
                buf.readShort(), buf.readBoolean() ? new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat()) : Vec3.ZERO);
    }

    private boolean initial() {
        return action == Action.GRAB || action == Action.COVER;
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entity).writeVarInt(session).writeEnum(action);
        buf.writeShort(grip).writeShort(amount).writeBoolean(initial());
        if (initial()) buf.writeFloat((float) hit.x).writeFloat((float) hit.y).writeFloat((float) hit.z);
    }

    @Override
    public boolean wellFormed() {
        return session > 0 && BlanketFold.validGrip(grip) && amount >= -BlanketFold.TRAVEL && amount <= BlanketFold.TRAVEL
                && (!initial() || Math.abs(hit.x) <= 4 && hit.y >= BlanketFold.MIN_SURFACE_Y - .001 && hit.y < 5 && hit.z >= -1 && hit.z <= 5
                && Math.abs(grip - BlanketFold.grip(hit.x, BlanketFold.foot(grip))) <= 1);
    }

    @Override
    public void apply(ServerPlayer player) {
        if (wellFormed() && player.level().getEntity(entity) instanceof SleepBlanketEntity blanket)
            blanket.handlePull(player, this);
    }
}
