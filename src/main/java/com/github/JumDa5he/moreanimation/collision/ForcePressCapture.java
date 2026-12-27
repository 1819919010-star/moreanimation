package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 在按下时校验原始射线。等待区分长短按期间，玩家可以正常转动准星。
 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class ForcePressCapture {
    private static final WeakHashMap<ServerPlayer, Press> LAST = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer, EyePath> MOTION = new WeakHashMap<>();

    private static final class EyePath {
        ResourceKey<Level> dimension;
        Vec3 last, previous;
        long tick;
    }

    private record Press(long sequence, long tick, UUID target, ResourceKey<Level> dimension, boolean pull,
                         ActivePushPullTarget.Claim claim, Vec3 origin, SustainedForceMath.View view,
                         CollisionImpactPacket.ManualContact contact, int localStamp) {
    }

    private ForcePressCapture() {
    }

    /**
     * 玩家自身的更新结束时仍处在临时预测位置。到服务端整刻结束后才记录实际接受的空手视点。
     */
    private static void sample(ServerPlayer player) {
        if (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()
                || !player.isAlive() || player.isPassenger() || player.isSpectator()) return;
        var path = MOTION.computeIfAbsent(player, ignored -> new EyePath());
        long now = player.level().getGameTime();
        var dimension = player.level().dimension();
        Vec3 eye = player.getEyePosition();
        path.previous = path.dimension == dimension && now == path.tick + 1 ? path.last : eye;
        path.last = eye;
        path.dimension = dimension;
        path.tick = now;
    }

    static Vec3 previousEye(ServerPlayer player, Vec3 current) {
        var path = MOTION.get(player);
        if (path == null || path.dimension != player.level().dimension()) return current;
        long age = player.level().getGameTime() - path.tick;
        if (age < 0 || age > 1) return current;
        return current.distanceToSqr(path.last) > 1.e-6 ? path.last : path.previous;
    }

    @SubscribeEvent
    public static void expire(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (CollisionReactionConfig.ENABLED.get() && CollisionReactionConfig.ACTIVE_ENABLED.get()
                && CollisionReactionConfig.LIFT_ENABLED.get()) {
            for (var player : event.getServer().getPlayerList().getPlayers()) sample(player);
        }
        if (LAST.isEmpty() || (event.getServer().getTickCount() & 7) != 0) return;
        LAST.entrySet().removeIf(entry -> {
            var player = entry.getKey();
            var press = entry.getValue();
            return player == null || player.isRemoved() || player.level().dimension() != press.dimension
                    || player.level().getGameTime() - press.tick > 24;
        });
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LAST.remove(player);
            MOTION.remove(player);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        LAST.clear();
        MOTION.clear();
    }

    public static void capture(ServerPlayer player, long id, int entityId, UUID uuid, boolean pull,
                               ActivePushPullTarget.Claim claim) {
        if (id <= 0 || player.containerMenu != player.inventoryMenu || !CollisionReactionConfig.SUSTAINED_ENABLED.get()
                || !(pull ? CollisionReactionConfig.CONTINUOUS_PULL : CollisionReactionConfig.CONTINUOUS_PUSH).get())
            return;
        long now = player.level().getGameTime();
        Press previous = LAST.get(player);
        if (previous != null && previous.dimension == player.level().dimension()
                && (previous.sequence >= id || previous.tick == now)) return;
        if (!(player.level().getEntity(entityId) instanceof EntityMaid maid) || !maid.getUUID().equals(uuid)) return;
        var contact = ActivePushPullTarget.verify(player, maid, claim, pull);
        LAST.put(player, new Press(id, now, uuid, player.level().dimension(), pull, claim, maid.position(),
                SustainedForceMath.View.capture(player), contact, ActivePushPullTarget.localModelStamp(maid)));
    }

    public static CollisionImpactPacket.ManualContact resolveTap(ServerPlayer player, EntityMaid maid, long id,
                                                                 ActivePushPullTarget.Claim claim, boolean pull) {
        if (maid.isSleeping() || claim == null || claim.region() == null) return null;
        if (claim.region().appendage() && !ForceMovement.available(player, maid, claim.region())) return null;
        Press press = LAST.get(player);
        if (press != null && press.sequence == id && !press.claim.equals(claim)) return null;
        return resolve(player, maid, id, claim, pull, false);
    }

    static SustainedForceMath.View startView(ServerPlayer player, long id) {
        Press press = LAST.get(player);
        return press != null && press.sequence == id ? press.view : SustainedForceMath.View.capture(player);
    }

    public static CollisionImpactPacket.ManualContact resolve(ServerPlayer player, EntityMaid maid, long id,
                                                              ActivePushPullTarget.Claim claim, boolean pull) {
        return resolve(player, maid, id, claim, pull, true);
    }

    private static CollisionImpactPacket.ManualContact resolve(ServerPlayer player, EntityMaid maid, long id,
                                                               ActivePushPullTarget.Claim claim, boolean pull, boolean held) {
        Press press = LAST.get(player);
        if (press == null || press.sequence != id) return ActivePushPullTarget.verify(player, maid, claim, pull);
        LAST.remove(player);
        var start = press.contact;
        long age = player.level().getGameTime() - press.tick;
        if (start == null || age < 0 || age > 24 || player.level().dimension() != press.dimension
                || !press.target.equals(maid.getUUID()) || pull != press.pull || !ActivePushPullTarget.allowed(player, maid)
                || claim.region() != press.claim.region() || claim.boneId() != press.claim.boneId()
                || !press.claim.appendageBone().equals(claim.appendageBone())
                || claim.modelStamp() != press.claim.modelStamp() || press.localStamp != ActivePushPullTarget.localModelStamp(maid)
                || !claim.offset().equals(press.claim.offset()) || !claim.pivotOffset().equals(press.claim.pivotOffset())
                || !ActivePushPullTarget.finite(claim.local()) || claim.local().lengthSqr() > 2.25) return null;
        Vec3 motion = maid.position().subtract(press.origin);
        Vec3 point = start.point().add(motion);
        double reach = CollisionReactionConfig.ACTIVE_DISTANCE.get();
        Vec3 eye = player.getEyePosition();
        if (held && pull && CollisionReactionConfig.LIFT_ENABLED.get() && !player.isPassenger()
                && (!player.onGround() || player.getAbilities().flying)) {
            // 按下时已经命中。等候长按的几刻允许跟着玩家升降，不能借此隔墙抓取或超过持续会话距离。
            double vertical = Math.abs(eye.y - press.view.eye().y);
            reach = Math.min(CollisionReactionConfig.SESSION_DISTANCE.get(), reach + Math.min(1.5, vertical));
        }
        if (point.distanceToSqr(eye) > reach * reach || ActivePushPullTarget.obstructed(player, eye, point))
            return null;
        return new CollisionImpactPacket.ManualContact(start.source(), start.player(), point, start.region(), start.bone(),
                start.pivot().add(motion), claim.local(), start.snapshotTick(), start.up(), start.zone());
    }
}
