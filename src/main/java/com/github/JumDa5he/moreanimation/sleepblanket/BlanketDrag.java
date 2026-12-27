package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.compat.network.BlanketPullPacket;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** 会话跟床位标记一起失效，不存档，也不持有玩家或区块引用。 */
final class BlanketDrag {
    private final UUID owner;
    private final int session, grip;
    private final Vec3 hit;
    private final BlanketFold from;
    private long received;

    private BlanketDrag(ServerPlayer player, BlanketPullPacket request, BlanketFold from) {
        owner = player.getUUID();
        session = request.session();
        grip = request.grip();
        hit = request.hit();
        received = player.level().getGameTime();
        this.from = from;
    }

    static boolean freeHand(Player player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isSleeping()
                && !player.isUsingItem() && player.getMainHandItem().isEmpty();
    }

    static boolean reachable(Player player, BlanketBed bed, Vec3 local) {
        Vec3 eye = player.getEyePosition(), target = bed.world(local);
        double distance = player.entityInteractionRange() + .18;
        if (eye.distanceToSqr(target) > distance * distance
                || bed.searchBox().distanceToSqr(eye) > distance * distance) return false;
        var block = player.level().clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
        return block.getType() == HitResult.Type.MISS || block.getBlockPos().equals(bed.head())
                || block.getBlockPos().equals(bed.head().relative(bed.facing().getOpposite()));
    }

    private static boolean allowed(ServerPlayer player, SleepBlanketEntity marker, Vec3 hit) {
        if (!freeHand(player) || player.level() != marker.level() || !SleepBlanketConfig.ENABLED.get()
                || !marker.blanketVisible() || marker.isRemoved() || marker.busy()) return false;
        var level = player.serverLevel();
        var bed = marker.bed();
        return marker.maidId().map(level::getEntity).orElse(null) instanceof EntityMaid maid
                && (maid.getOwnerUUID() == null || maid.isOwnedBy(player)) && bed.contains(maid)
                && reachable(player, bed, hit);
    }

    static BlanketDrag begin(ServerPlayer player, SleepBlanketEntity marker, BlanketPullPacket request) {
        if (!allowed(player, marker, request.hit())) return null;
        if (request.action() == BlanketPullPacket.Action.COVER) {
            marker.publish(BlanketFold.CLOSED, BlanketFold.NO_GRIP);
            return null;
        }
        if (request.action() != BlanketPullPacket.Action.GRAB) return null;
        var drag = new BlanketDrag(player, request, marker.fold());
        marker.publish(drag.from, drag.grip);
        return drag;
    }

    boolean expired(ServerLevel level, SleepBlanketEntity marker) {
        if (level.getGameTime() - received > 18) return true;
        var player = level.getServer().getPlayerList().getPlayer(owner);
        return player == null || !allowed(player, marker, hit);
    }

    boolean advance(ServerPlayer player, SleepBlanketEntity marker, BlanketPullPacket request) {
        if (!owner.equals(player.getUUID()) || session != request.session() || grip != request.grip()) return false;
        boolean flip = request.action() == BlanketPullPacket.Action.FLIP;
        boolean finish = flip || request.action() == BlanketPullPacket.Action.RELEASE;
        long now = marker.level().getGameTime();
        if (!finish && (request.action() != BlanketPullPacket.Action.MOVE || received == now)) return false;
        if (!allowed(player, marker, hit)) {
            marker.publish(marker.fold(), BlanketFold.NO_GRIP);
            return true;
        }
        received = now;
        var next = flip ? from.flip(grip) : from.pull(grip, request.amount());
        marker.publish(next, finish ? BlanketFold.NO_GRIP : grip);
        return finish;
    }
}
