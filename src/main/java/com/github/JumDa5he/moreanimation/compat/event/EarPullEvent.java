package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.BodyPlayback;
import com.github.JumDa5he.moreanimation.hand.FlickSession;
import com.github.JumDa5he.moreanimation.hand.HandPoses;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

@Mod.EventBusSubscriber(modid = "moreanimation")
public final class EarPullEvent {
    private static final int EAR_PULL_ANIM_TICKS = 46;
    private static final int LONG_PRESS_TICKS = 10;
    private static final int HOLD_TIMEOUT_TICKS = 20;
    private static final double HOLD_MAX_DISTANCE = 12;
    private static final double DRAG_RESPONSE = .35, DRAG_MAX_SPEED = .55, DRAG_VELOCITY_BLEND = .65;
    private static final double TARGET_DISTANCE = .8;
    private static final Map<EntityMaid, Long> READY = new WeakHashMap<>();
    private static final Map<UUID, Hold> HOLDS = new HashMap<>();

    private static final class Hold {
        final UUID holder, gesture, token = UUID.randomUUID();
        final EntityMaid maid;
        final long start;
        long last;

        final InteractionHand slot;
        final ItemStack hand;

        Hold(ServerPlayer player, EntityMaid maid, UUID gesture, long now, InteractionHand slot) {
            this.slot = slot;
            this.hand = slot == null ? ItemStack.EMPTY : player.getItemInHand(slot);
            this.maid = maid;
            this.gesture = gesture;
            holder = player.getUUID();
            start = last = now;
        }

        boolean hair() {
            return slot != null;
        }

        boolean matches(ServerPlayer player, EntityMaid target, UUID input) {
            return !hair() && target == maid && holder.equals(player.getUUID()) && gesture.equals(input);
        }
    }

    private EarPullEvent() {
    }

    public static boolean controls(EntityMaid maid) {
        if (!maid.level().isClientSide) return HOLDS.containsKey(maid.getUUID());
        var type = InteractionAnimationGuard.type(maid);
        return type == InteractionAnimationGuard.Kind.EAR_PULL || type == InteractionAnimationGuard.Kind.HAIR_PULL;
    }

    public static void toggleHair(ServerPlayer player, EntityMaid maid) {
        Hold active = HOLDS.get(InteractionAnimationGuard.participant(player.getUUID()));
        if (active != null && active.hair() && active.holder.equals(player.getUUID())) {
            finish(active, false);
            return;
        }
        if (!HandPoses.holding(player)) return;
        if (!FlickSession.handTarget(player, maid) || maid.isPassenger() || maid.isVehicle()) {
            player.displayClientMessage(Component.translatable("message.moreanimation.hair_pull.target"), true);
            return;
        }
        HandPoses.interruptCircle(player);
        Hold hold = new Hold(player, maid, UUID.randomUUID(), maid.level().getGameTime(), HandPoses.preferred(player));
        if (!InteractionAnimationGuard.acquire(maid, InteractionAnimationGuard.Kind.HAIR_PULL, hold.token, hold.holder))
            return;
        if (!MaidAnimationData.start(maid, ActionCatalog.HAIR_STRUGGLE, Integer.MAX_VALUE,
                MaidAnimationData.PRIORITY_INTERACTION, false)) {
            InteractionAnimationGuard.release(maid.getUUID(), hold.token);
            return;
        }
        HOLDS.put(maid.getUUID(), hold);
        QuickPull.tug(player, maid);
    }

    public static void triggerEarPull(ServerPlayer player, EntityMaid maid) {
        Hold existing = HOLDS.get(maid.getUUID());
        if (existing == null) begin(player, maid, UUID.randomUUID(), 0);
        else keep(player, maid, existing.gesture);
    }

    public static void endEarPull(ServerPlayer player, EntityMaid maid) {
        Hold existing = HOLDS.get(maid.getUUID());
        if (existing != null) end(player, maid, existing.gesture);
    }

    public static void begin(ServerPlayer player, EntityMaid maid, UUID gesture, int side) {
        if (!QuickPull.allowed(player, maid) || side < -1 || side > 1) return;
        long now = maid.level().getGameTime();
        if (READY.getOrDefault(maid, 0L) > now) return;
        Hold hold = new Hold(player, maid, gesture, now, null);
        String action = (side == 0 ? maid.getRandom().nextBoolean() : side > 0) ? "ear_pull_right" : "ear_pull_left";
        if (!InteractionAnimationGuard.acquire(maid, InteractionAnimationGuard.Kind.EAR_PULL, hold.token, hold.holder))
            return;
        if (!MaidAnimationData.start(maid, action, 72000, MaidAnimationData.PRIORITY_INTERACTION, false)) {
            InteractionAnimationGuard.release(maid.getUUID(), hold.token);
            return;
        }
        HOLDS.put(maid.getUUID(), hold);
        READY.put(maid, now + 20);
        QuickPull.tug(player, maid);
    }

    public static void keep(ServerPlayer player, EntityMaid maid, UUID gesture) {
        Hold hold = HOLDS.get(maid.getUUID());
        if (hold != null && hold.matches(player, maid, gesture) && valid(player, hold))
            hold.last = maid.level().getGameTime();
    }

    public static void end(ServerPlayer player, EntityMaid maid, UUID gesture) {
        Hold hold = HOLDS.get(maid.getUUID());
        if (hold != null && hold.matches(player, maid, gesture))
            finish(hold, maid.level().getGameTime() - hold.start < LONG_PRESS_TICKS);
    }

    private static void finish(Hold hold, boolean tap) {
        if (!HOLDS.remove(hold.maid.getUUID(), hold)) return;
        if (tap) BodyPlayback.finishTap(hold.maid, hold.token, EAR_PULL_ANIM_TICKS);
        InteractionAnimationGuard.release(hold.maid.getUUID(), hold.token);
    }

    private static boolean valid(Player player, Hold hold) {
        EntityMaid maid = hold.maid;
        if (player == null || !player.isAlive() || player.isSpectator() || player.level() != maid.level()
                || !hold.token.equals(InteractionAnimationGuard.session(maid))) return false;
        if (hold.hair()) {
            // 只看开始时抓住的那只手。移开视线、松键、走动和另一只手换物品都不影响拖行。
            return HandPoses.holding(player) && player.getItemInHand(hold.slot) == hold.hand
                    && !hold.hand.isEmpty() && maid.isOwnedBy(player) && !maid.isSleeping()
                    && !maid.isPassenger() && !maid.isVehicle()
                    && MaidAnimationData.isActive(maid, ActionCatalog.HAIR_STRUGGLE);
        }
        return player.getMainHandItem().isEmpty() && InteractionAnimationGuard.canAcquire(maid)
                && player.distanceToSqr(maid) <= HOLD_MAX_DISTANCE * HOLD_MAX_DISTANCE
                && MaidAnimationData.activeAction(maid).startsWith("ear_pull_");
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || HOLDS.isEmpty() || !(event.level instanceof ServerLevel level))
            return;
        long now = level.getGameTime();
        for (var hold : new ArrayList<>(HOLDS.values())) {
            if (hold.maid.level() != level) continue;
            Player holder = level.getPlayerByUUID(hold.holder);
            if ((!hold.hair() && now - hold.last > HOLD_TIMEOUT_TICKS) || !valid(holder, hold)) finish(hold, false);
            else follow(hold.maid, holder);
        }
    }

    private static void follow(EntityMaid maid, Player holder) {
        double dx = maid.getX() - holder.getX();
        double dz = maid.getZ() - holder.getZ();
        Vec3 look = holder.getLookAngle();
        double lx = look.x;
        double lz = look.z;
        double len = Math.hypot(lx, lz);
        if (len < 0.001D) {
            lx = 0.0D;
            lz = -1.0D;
            len = 1.0D;
        }
        lx /= len;
        lz /= len;
        double tx = holder.getX() + lx * TARGET_DISTANCE;
        double tz = holder.getZ() + lz * TARGET_DISTANCE;
        double mdx = tx - maid.getX();
        double mdz = tz - maid.getZ();
        double mdist = Math.hypot(mdx, mdz);
        Vec3 holderVelocity = holder.getDeltaMovement();
        double targetVx = Mth.clamp(holderVelocity.x + mdx * DRAG_RESPONSE,
                -DRAG_MAX_SPEED, DRAG_MAX_SPEED);
        double targetVz = Mth.clamp(holderVelocity.z + mdz * DRAG_RESPONSE,
                -DRAG_MAX_SPEED, DRAG_MAX_SPEED);
        if (mdist < 0.05D) {
            targetVx = holderVelocity.x;
            targetVz = holderVelocity.z;
        }
        Vec3 velocity = maid.getDeltaMovement();
        double vx = velocity.x + (targetVx - velocity.x) * DRAG_VELOCITY_BLEND;
        double vz = velocity.z + (targetVz - velocity.z) * DRAG_VELOCITY_BLEND;
        maid.getNavigation().stop();
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        maid.getBrain().eraseMemory(MemoryModuleType.PATH);
        maid.setDeltaMovement(vx, velocity.y, vz);
        maid.hurtMarked = true;
        // 面朝玩家（MC 坐标轴换算 +180 修正朝向）
        float yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) + 90.0F;
        maid.setYRot(yaw);
        maid.setYBodyRot(yaw);
        maid.setYHeadRot(yaw);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof EntityMaid maid) {
            READY.remove(maid);
            Hold hold = HOLDS.get(maid.getUUID());
            if (hold != null && hold.maid == maid) finish(hold, false);
        } else if (event.getEntity() instanceof ServerPlayer player) {
            Hold hold = HOLDS.get(InteractionAnimationGuard.participant(player.getUUID()));
            if (hold != null) finish(hold, false);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        for (Hold hold : new ArrayList<>(HOLDS.values())) finish(hold, false);
        READY.clear();
    }
}
