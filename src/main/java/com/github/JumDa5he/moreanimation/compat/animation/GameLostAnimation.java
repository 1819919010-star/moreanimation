package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.compat.event.JadeFootEvent;
import com.github.JumDa5he.moreanimation.compat.event.StandingHandEvent;
import com.github.JumDa5he.moreanimation.compat.event.ThunderSleepEvent;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.sleepblanket.AutoMaidBlanket;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 服务端连续动作调度。环境、随机进度和受击计数只随当前实体存活。
 */
public final class GameLostAnimation {
    private static final Map<EntityMaid, GameLostAnimation> STATES = new WeakHashMap<>();
    private static final int TASTE_TICKS = 45;
    private static final int CONTINUOUS_DURATION = 72000;

    private final IdleSchedule schedule = new IdleSchedule();
    private final MaidSurroundings surroundings = new MaidSurroundings();
    private long tasteStart = -1;
    private int attacks;
    private long lastAttack;

    private record Desired(String action, int priority, boolean lockMovement) {
    }

    private GameLostAnimation() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(GameLostAnimation::hurt);
    }

    private static GameLostAnimation state(EntityMaid maid) {
        return STATES.computeIfAbsent(maid, ignored -> new GameLostAnimation());
    }

    private static void hurt(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof EntityMaid maid) || maid.level().isClientSide()
                || !(event.getSource().getEntity() instanceof Player)) return;
        var state = state(maid);
        long now = maid.level().getGameTime();
        state.attacks = now - state.lastAttack <= 100 ? state.attacks + 1 : 1;
        state.lastAttack = now;
        if (state.attacks >= 5 && MaidAnimationData.start(maid, "hurt", ActionCatalog.duration("hurt"),
                MaidAnimationData.PRIORITY_INTERACTION, false)) state.attacks = 0;
    }

    public static void serverTick(EntityMaid maid) {
        if (maid.level().isClientSide()) return;
        ThunderSleepEvent.serverTick(maid);
        if (!ThunderSleepEvent.isActive(maid) && !StandingHandEvent.controls(maid) && !GroomingSession.controls(maid)) {
            JadeFootEvent.serverTick(maid);
        }
        if (!maid.isAlive()) return;
        if (ThunderSleepEvent.isActive(maid) || InteractionAnimationGuard.protectedMaid(maid)) {
            var state = STATES.get(maid);
            if (state != null) {
                // 弹额头未要求起立，暂停随机动作时保留已抽到的基础坐姿。
                if (maid.isMaidInSittingPose() && InteractionAnimationGuard.type(maid) == InteractionAnimationGuard.Kind.FLICK)
                    state.schedule.stopClip();
                else state.schedule.reset();
                state.tasteStart = -1;
            }
            return;
        }
        var state = state(maid);
        state.surroundings.tick(maid);
        Desired desired = state.desiredContinuousAction(maid);
        var current = BodyPlayback.current(maid);
        boolean managed = current != null && current.origin() == BodyPlayback.Origin.CONTINUOUS;
        if (desired == null) {
            if (managed) MaidAnimationData.stop(maid);
            return;
        }
        if (current != null && (desired.action().equals(current.action()) || !managed && current.priority() >= desired.priority()))
            return;
        BodyRequests.submit(maid, new BodyRequests.Request(desired.action(), CONTINUOUS_DURATION,
                desired.priority(), desired.lockMovement(), BodyPlayback.Origin.CONTINUOUS));
    }

    public static boolean startColdShiver(EntityMaid maid, int duration) {
        return !MaidAnimationData.isActive(maid, "cold_hug_shiver")
                && MaidAnimationData.start(maid, "cold_hug_shiver", duration, MaidAnimationData.PRIORITY_INJURED, false);
    }

    public static boolean isRestrained(EntityMaid maid) {
        return maid.isLeashed();
    }

    private static Desired desired(String action, int priority, boolean lockMovement) {
        return new Desired(action, priority, lockMovement);
    }

    private static boolean ownerHolds(EntityMaid maid, Item item) {
        return maid.getOwner() instanceof Player owner && owner.getMainHandItem().is(item);
    }

    private Desired desiredContinuousAction(EntityMaid maid) {
        String basePoseAction = schedule.base(maid);
        if (maid.isSleeping()) {
            // 袖子与长尾缠在身下时先仰卧拉被，松手后继续原来抽中的睡姿，不改池子也不重抽。
            boolean curled = !maid.isYsmModel() && ("moresleep3".equals(basePoseAction) || "moresleep5".equals(basePoseAction));
            if (AutoMaidBlanket.arranging(maid, curled)) {
                String pose = curled ? "moresleep4" : basePoseAction;
                return pose == null ? null : desired(pose, MaidAnimationData.PRIORITY_RANDOM, false);
            }
            String scheduled = schedule.select(maid);
            if (scheduled != null) {
                return desired(scheduled, MaidAnimationData.PRIORITY_RANDOM, false);
            }
            return basePoseAction == null ? null
                    : desired(basePoseAction, MaidAnimationData.PRIORITY_RANDOM, false);
        }
        boolean coldLongEnough = surroundings.snow(maid);
        if (maid.getHealth() < maid.getMaxHealth() * 0.3f && !MaidAnimationData.hasAttackWorkOrTarget(maid)) {
            return desired("morebeg", MaidAnimationData.PRIORITY_INJURED, true);
        }
        if (maid.isInWater() && maid.getAirSupply() <= 0) {
            return desired("drowning", MaidAnimationData.PRIORITY_INJURED, false);
        }
        if (coldLongEnough) {
            return desired("cold_hug_shiver", MaidAnimationData.PRIORITY_INJURED, false);
        }
        if (surroundings.hooked(maid)) {
            return desired("catchbyhook", MaidAnimationData.PRIORITY_INTERACTION, false);
        }
        if (maid.isMaidInSittingPose() && surroundings.berries(maid)) {
            return desired("weidu", MaidAnimationData.PRIORITY_MANUAL, false);
        }
        if (ownerHolds(maid, Items.WHITE_WOOL)) {
            return desired("sleep2", MaidAnimationData.PRIORITY_MANUAL, false);
        }
        if (maid.isMaidInSittingPose() && ownerHolds(maid, Items.ROTTEN_FLESH)) {
            if (tasteStart < 0) tasteStart = maid.tickCount;
            return desired(maid.tickCount - tasteStart < TASTE_TICKS ? "tastetail" : "eattail",
                    MaidAnimationData.PRIORITY_MANUAL, false);
        }
        tasteStart = -1;
        String scheduled = schedule.select(maid);
        if (scheduled != null) {
            if ("tastetail".equals(scheduled) && schedule.elapsed(maid) >= TASTE_TICKS) {
                scheduled = "eattail";
            }
            if ("ha".equals(scheduled) && maid.getOwner() instanceof Player player) MaidSurroundings.face(maid, player);
            return desired(scheduled, MaidAnimationData.PRIORITY_RANDOM, false);
        }

        if (isRestrained(maid)) {
            return desired(maid.onGround() ? "game_lost2" : "hang",
                    MaidAnimationData.PRIORITY_RANDOM, false);
        }
        if (surroundings.cake(maid)) return desired("tailcircle", MaidAnimationData.PRIORITY_RANDOM, false);
        if (!maid.isMaidInSittingPose() && !maid.isSleeping() && ownerHolds(maid, Items.IRON_NUGGET)) {
            return desired("dance1", MaidAnimationData.PRIORITY_RANDOM, false);
        }
        if (ownerHolds(maid, Items.SUGAR)) return desired("circledance", MaidAnimationData.PRIORITY_RANDOM, false);
        if (ownerHolds(maid, Items.STICK)) {
            return desired("CLEANTAIL", MaidAnimationData.PRIORITY_RANDOM, false);
        }
        if (basePoseAction != null) {
            return desired(basePoseAction, MaidAnimationData.PRIORITY_RANDOM, false);
        }
        return null;
    }

    public static String scheduledAnim(EntityMaid maid, String pose) {
        if (maid.level().isClientSide) {
            String active = MaidAnimationData.activeAction(maid);
            return ActionCatalog.allowed(pose, active) ? active : null;
        }
        var state = STATES.get(maid);
        return state == null ? null : state.schedule.current(maid, pose);
    }

    public static long scheduledElapsed(EntityMaid maid) {
        if (maid.level().isClientSide) {
            var frame = BodyPlayback.current(maid);
            return frame == null ? -1 : maid.level().getGameTime() - frame.start();
        }
        var state = STATES.get(maid);
        return state == null ? -1L : state.schedule.elapsed(maid);
    }

    public static boolean isScheduledActive(EntityMaid maid, String state) {
        return scheduledAnim(maid, state) != null;
    }

    public static void clear(EntityMaid maid) {
        if (maid.level().isClientSide) return;
        STATES.remove(maid);
        MaidAnimationData.clearTransientExpression(maid);
        JadeFootEvent.clear(maid);
    }

    public static void clearAll() {
        STATES.clear();
        JadeFootEvent.clearAll();
    }
}
