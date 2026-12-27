package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.animation.BodyPlayback;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.compat.network.TailStepSyncPacket;
import com.github.JumDa5he.moreanimation.core.ModDamageTypes;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 玩家可以自由走动，只有女仆暂时停步。落脚后以世界落点检查距离。 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class TailStepEvent {
    public static final int LAND = 13, LOOP = 30, SAD_TICKS = 40;
    private static final int PRESS_TICKS = 10 * 20, TUG_TICKS = 15 * 20;
    private static final Map<UUID, Step> ACTIVE = new HashMap<>();
    private static final Map<UUID, Step> TARGETS = new HashMap<>();

    private static final class Step {
        final UUID player, token;
        final MaidRef target;
        final Vec3 origin;
        final String bone;
        final long start;
        final boolean left;
        final float yaw;
        final int model;
        Vec3 point;
        boolean fixed;
        long landedAt = -1;

        Step(ServerPlayer player, EntityMaid maid, UUID token, ActivePushPullTarget.Claim hit, boolean left) {
            this.player = player.getUUID();
            this.token = token;
            target = new MaidRef(maid);
            origin = maid.position();
            start = maid.level().getGameTime();
            bone = hit.appendageBone();
            model = ActivePushPullTarget.localModelStamp(maid);
            yaw = maid.yBodyRot;
            Vec3 p = origin.add(hit.offset());
            point = new Vec3(p.x, origin.y + .1, p.z);
            this.left = left;
        }

        TailStepSyncPacket packet(boolean ended) {
            return new TailStepSyncPacket(target, player, token, start, bone, left, point, fixed, ended);
        }
    }

    public static boolean controls(EntityMaid maid) {
        if (maid.level().isClientSide) return false;
        var step = TARGETS.get(maid.getUUID());
        return step != null && step.target.matches(maid) && step.token.equals(InteractionAnimationGuard.session(maid));
    }

    public static boolean paired(Entity a, Entity b) {
        if (ACTIVE.isEmpty()) return false;
        var step = ACTIVE.get(a instanceof Player ? a.getUUID() : b.getUUID());
        return step != null && step.target.uuid().equals(a instanceof Player ? b.getUUID() : a.getUUID());
    }

    private static boolean supported(EntityMaid maid) {
        return maid.onGround() || !maid.level().noCollision(maid, maid.getBoundingBox().move(0, -.045, 0));
    }

    public static boolean ready(Player p) {
        return p.getMainHandItem().is(ModItems.JADE_FOOT.get()) && p.isAlive() && !p.isRemoved() && !p.isSpectator() && !p.isPassenger() && !p.isSleeping()
                && !p.getAbilities().flying && !p.isFallFlying() && !p.isSwimming();
    }

    public static boolean near(Player p, Vec3 point, double distance) {
        return point.subtract(p.position()).horizontalDistanceSqr() <= distance * distance;
    }

    public static void start(ServerPlayer player, EntityMaid maid, ActivePushPullTarget.Claim hit, boolean left) {
        if (!ready(player) || !player.onGround() || !supported(maid) || maid.isPassenger() || maid.isVehicle()
                || player.containerMenu != player.inventoryMenu || player.level() != maid.level()
                || maid.isInvisible() || !maid.isPickable() || Math.abs(player.getY() - maid.getY()) > .7
                || maid.getPersistentData().getBoolean("moreanimation_tailCut")
                || InteractionAnimationGuard.playerBusy(player.getUUID()) || ACTIVE.containsKey(player.getUUID())
                || SustainedForceSessions.controlled(maid) || MaidAnimationData.locksMovement(maid)
                || MaidInteractionEvent.isMovementControlled(maid) || !near(player, maid.position().add(hit.offset()), 1.05)
                || !ActivePushPullTarget.tailInSight(player, maid, hit)) return;
        var token = UUID.randomUUID();
        if (!InteractionAnimationGuard.acquire(maid, InteractionAnimationGuard.Kind.TAIL_STEP, token, player.getUUID())) return;
        Step step = new Step(player, maid, token, hit, left);
        if (!MaidAnimationData.start(maid, "tail_step", LOOP + 2, MaidAnimationData.PRIORITY_INTERACTION, true)) {
            InteractionAnimationGuard.release(maid.getUUID(), token);
            return;
        }
        ACTIVE.put(step.player, step);
        TARGETS.put(step.target.uuid(), step);
        MaidAnimationData.freeze(maid);
        publish(maid, step, false);
    }

    private static void publish(EntityMaid maid, Step step, boolean end) {
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid), step.packet(end));
    }

    public static void contact(ServerPlayer p, UUID token, boolean release, Vec3 offset) {
        Step s = ACTIVE.get(p.getUUID());
        if (s == null || !token.equals(s.token)) return;
        var maid = s.target.resolve(p.level());
        if (release) {
            finish(s, maid, true);
            return;
        }
        long age = p.level().getGameTime() - s.start;
        if (s.fixed || age < LAND - 2 || age > 50 || maid == null || !ready(p)
                || !(offset.horizontalDistanceSqr() <= 2.25 && offset.y >= -.05 && offset.y <= .85)) return;
        Vec3 planted = s.origin.add(offset);
        if (planted.distanceToSqr(s.point) > 2.25) return;
        s.point = planted;
        s.fixed = true;
        publish(maid, s, false);
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ACTIVE.isEmpty() || !(event.player instanceof ServerPlayer p)) return;
        Step s = ACTIVE.get(p.getUUID());
        if (s == null) return;
        var maid = s.target.resolve(p.level());
        long now = p.level().getGameTime();
        long age = now - s.start;
        var frame = maid == null ? null : BodyPlayback.current(maid);
        if (frame == null || !s.token.equals(frame.session()) || !s.token.equals(InteractionAnimationGuard.session(maid))
                || !maid.isAlive() || maid.isPassenger() || maid.isSleeping() || maid.getTarget() != null
                || s.model != ActivePushPullTarget.localModelStamp(maid) || maid.getPersistentData().getBoolean("moreanimation_tailCut")
                || age < 0 || maid.position().distanceToSqr(s.origin) > .16) {
            finish(s, maid, false);
            return;
        }
        if (!ready(p) || !near(p, s.point, 1.5) || Math.abs(p.getY() - s.origin.y) > .78) {
            finish(s, maid, true);
            return;
        }
        maid.setYRot(s.yaw);
        maid.setYBodyRot(s.yaw);
        maid.setYHeadRot(s.yaw);
        // 伤害只认服务端的落脚时刻。落点回包可能早到、迟到或重复，均不参与伤害结算。
        if (s.landedAt < 0 && age >= LAND) {
            s.landedAt = now;
            maid.level().playSound(null, s.point.x, s.point.y, s.point.z, SoundEvents.SLIME_SQUISH,
                    SoundSource.NEUTRAL, .85f, 1.05f);
            maid.hurt(ModDamageTypes.playing(maid.level()), 1.0f);
            if (!maid.isAlive() || maid.isRemoved() || ACTIVE.get(s.player) != s) {
                finish(s, maid, false);
                return;
            }
            maid.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.tail_step");
        }
        // 只推进当前踩尾会话。以实际落脚和拉扯开始的游戏刻计时，换段沿用原脚、尾链和落点。
        String next = switch (frame.action()) {
            case "tail_step" -> age >= LOOP ? "step2" : null;
            case "step2" -> s.landedAt >= 0 && now - s.landedAt > PRESS_TICKS ? "tail_step_tug" : null;
            case "tail_step_tug" -> now - frame.start() > TUG_TICKS ? "tail_step_break" : null;
            default -> null;
        };
        if (next != null && !MaidAnimationData.start(maid, next, Integer.MAX_VALUE, MaidAnimationData.PRIORITY_INTERACTION, true))
            finish(s, maid, true);
    }

    private static void finish(Step step, EntityMaid maid, boolean react) {
        if (!ACTIVE.remove(step.player, step)) return;
        TARGETS.remove(step.target.uuid(), step);
        boolean owns = maid != null && step.token.equals(InteractionAnimationGuard.session(maid));
        InteractionAnimationGuard.release(step.target.uuid(), step.token);
        if (maid == null || maid.isRemoved()) return;
        publish(maid, step, true);
        if (owns && react && step.landedAt >= 0) CryingEvent.steppedOn(maid);
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof EntityMaid maid && event.getEntity() instanceof ServerPlayer player) {
            var s = TARGETS.get(maid.getUUID());
            if (s != null && s.target.matches(maid))
                MoreAnimationNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), s.packet(false));
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (ACTIVE.isEmpty() || event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof ServerPlayer player) {
            Step step = ACTIVE.get(player.getUUID());
            if (step != null) finish(step, step.target.resolve(player.level()), false);
        } else if (event.getEntity() instanceof EntityMaid maid) {
            var step = TARGETS.get(maid.getUUID());
            if (step != null && step.target.matches(maid)) finish(step, maid, false);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        ACTIVE.clear();
        TARGETS.clear();
    }
}
