package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.collision.LiftSeat;
import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.BodyRequests;
import com.github.JumDa5he.moreanimation.compat.animation.DeathPresentation;
import com.github.JumDa5he.moreanimation.compat.animation.GameLostAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.KneelRetchActions;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.config.MoreAnimationConfig;
import com.github.JumDa5he.moreanimation.core.HandItem;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.JumDa5he.moreanimation.sack.SackInteractions;
import com.github.JumDa5he.moreanimation.hand.HandPoses;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = "moreanimation")
public class MaidInteractionEvent {
    private static final String BOW_ARMED = "moreanimation_bow_armed";
    private static final String BOW_INSIDE = "moreanimation_bow_inside";
    private static final String BOW_COOLDOWN = "moreanimation_bow_cooldown";
    private static final String BOW_RESTORE_SIT = "moreanimation_bow_restore_sit";
    private static final String BOW_RESTORE_AT = "moreanimation_bow_restore_at";
    private static final String BOW_RESTORE_ACTION = "moreanimation_bow_restore_action";
    private static final String CONTROL_ACTIVE = "moreanimation_interaction_control";
    private static final String CONTROL_WAS_SITTING = "moreanimation_interaction_was_sitting";
    private static final Set<String> VALID_INTERACTIONS = Set.of(
            "pet_owner", "pet_maid", "hug_owner", "hug_maid");
    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Session> PARTICIPANTS = new HashMap<>();
    private static final Set<AttackEntityEvent> HAND_ATTACK_EVENTS =
            Collections.newSetFromMap(new WeakHashMap<>());

    private MaidInteractionEvent() {
    }

    static void restoreControl(EntityMaid maid) {
        if (maid.getPersistentData().getBoolean(CONTROL_ACTIVE) && !isMovementControlled(maid)) endControl(maid);
    }

    static void tickBowAndRefuse(EntityMaid maid) {
        if (MaidAmbientReactionEvent.isFearPlaying(maid)) return;
        if (InteractionAnimationGuard.protectedMaid(maid)) return;
        if (!(maid.getOwner() instanceof Player owner) || !owner.isAlive()) return;
        String active = MaidAnimationData.activeAction(maid);
        if ("maid_bow".equals(active) || "kneel_bow".equals(active)) face(maid, owner);
        if (KneelRetchActions.isAction(active)) return;
        long now = maid.level().getGameTime();
        boolean inside = maid.distanceToSqr(owner) <= 9.0D;
        boolean wasInside = maid.getPersistentData().getBoolean(BOW_INSIDE);
        if (!inside) {
            maid.getPersistentData().putBoolean(BOW_ARMED, true);
            maid.getPersistentData().putBoolean(BOW_INSIDE, false);
        } else {
            maid.getPersistentData().putBoolean(BOW_INSIDE, true);
            if (MoreAnimationConfig.isOwnerApproachBowEnabled()
                    && !wasInside && maid.getPersistentData().getBoolean(BOW_ARMED)
                    && now >= maid.getPersistentData().getLong(BOW_COOLDOWN)
                    && !(owner instanceof ServerPlayer player && HandPoses.showingHeart(player)
                    && maid.position().subtract(player.position()).dot(player.getLookAngle()) > 0)) {
                boolean wasSitting = maid.isMaidInSittingPose();
                if (wasSitting) maid.setInSittingPose(false);
                face(maid, owner);
                String bow = MoreAnimationConfig.selectOwnerBowAction(maid.getRandom());
                int bowTicks = "kneel_bow".equals(bow)
                        ? KneelRetchActions.OWNER_KNEEL_TICKS
                        : MaidAnimationData.duration("maid_bow");
                if (MaidAnimationData.requestBody(maid, bow, bowTicks,
                        MaidAnimationData.PRIORITY_INTERACTION, true)) {
                    maid.getPersistentData().putLong(BOW_COOLDOWN, now + 1200);
                    maid.getPersistentData().putBoolean(BOW_ARMED, false);
                    if (wasSitting) {
                        maid.getPersistentData().putBoolean(BOW_RESTORE_SIT, true);
                        maid.getPersistentData().putLong(BOW_RESTORE_AT,
                                now + bowTicks);
                        maid.getPersistentData().putString(BOW_RESTORE_ACTION, bow);
                    }
                } else if (wasSitting) {
                    maid.setInSittingPose(true);
                }
            }
        }

        // 持有黑名单食物的反馈统一由情绪观察处理，不再同时抢占身体播放 refuse。
    }

    /**
     * 取回行礼开始前的坐姿。配对接手时直接传递标记，避免临时坐下打断寻路。
     */
    private static boolean takeBowSeat(EntityMaid maid) {
        var tag = maid.getPersistentData();
        if (!tag.getBoolean(BOW_RESTORE_SIT)) return false;
        tag.remove(BOW_RESTORE_SIT);
        tag.remove(BOW_RESTORE_AT);
        tag.remove(BOW_RESTORE_ACTION);
        return true;
    }

    public static void finishBowForReaction(EntityMaid maid) {
        if (takeBowSeat(maid)) maid.setInSittingPose(true);
    }

    static void restoreBowPose(EntityMaid maid) {
        if (!maid.getPersistentData().getBoolean(BOW_RESTORE_SIT)) return;
        boolean cancelledKneel = "kneel_bow".equals(maid.getPersistentData().getString(BOW_RESTORE_ACTION))
                && !MaidAnimationData.isActive(maid, "kneel_bow");
        if (!cancelledKneel && maid.level().getGameTime() < maid.getPersistentData().getLong(BOW_RESTORE_AT)) return;
        finishBowForReaction(maid);
    }

    static boolean isBlacklistedFood(ItemStack stack) {
        return MoodVisualController.isBlacklistedFood(stack);
    }

    static void groundContact(EntityMaid maid, DamageSource source) {
        if (isGroundContactDamage(source) && !MaidAnimationData.isActive(maid, "ground_hurt")) {
            MaidAnimationData.requestBody(maid, "ground_hurt", MaidAnimationData.duration("ground_hurt"),
                    MaidAnimationData.PRIORITY_INJURED, false);
        }
    }

    /**
     * 保留原单次重伤阈值和地面接触伤害排除；开关只控制身体动作。
     */
    public static boolean isSevereInjury(EntityMaid maid, DamageSource source, float finalDamage) {
        return maid.isAlive() && !isGroundContactDamage(source)
                && finalDamage >= MoreAnimationConfig.getInjuredDamageThreshold();
    }

    private static boolean isGroundContactDamage(DamageSource source) {
        return source.is(DamageTypes.HOT_FLOOR)
                || source.is(DamageTypes.CACTUS)
                || source.is(DamageTypes.SWEET_BERRY_BUSH)
                || source.is(DamageTypes.IN_FIRE);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        EntityMaid maid = event.maid();
        cancelSessionsFor(maid);
        String action = classifyDeath(event.source());
        if (action == null) return;
        int duration = MaidAnimationData.duration(action);
        if (MaidAnimationData.requestBody(maid, action, duration, MaidAnimationData.PRIORITY_DEATH, true)) {
            DeathPresentation.begin(maid, duration);
        }
    }

    @SubscribeEvent
    public static void onHandAttack(AttackEntityEvent event) {
        if (SackInteractions.isPackingAttack(event)) return;
        if (!(event.getTarget() instanceof EntityMaid maid) || !HandPoses.holding(event.getEntity())) return;
        var main = event.getEntity().getMainHandItem();
        if (main.is(ModItems.JADE_FOOT.get())) return;
        // 副手推倒自己的女仆时，不让主手武器额外结算一次攻击。
        if (!main.isEmpty() && !(main.getItem() instanceof HandItem) && maid.isOwnedBy(event.getEntity()))
            event.setCanceled(true);
        if (event.getEntity() instanceof ServerPlayer player) HandPoses.interruptCircle(player);
        if (!maid.level().isClientSide() && HAND_ATTACK_EVENTS.add(event)
                && MaidAnimationData.requestBody(maid, "fear_retreat_fall",
                MaidAnimationData.duration("fear_retreat_fall"),
                MaidAnimationData.PRIORITY_INTERACTION, true)) {
            ItemInteractionMoodEvent.handPushed(maid, event.getEntity());
            if (event.getEntity() instanceof ServerPlayer player) HandPoses.pushed(player);
        }
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) {
            if (isMovementControlled(maid)) cancelSessionsFor(maid);
            GameLostAnimation.clear(maid);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        MaidAnimationData.clearExpressionPlaybackCaches();
        HAND_ATTACK_EVENTS.clear();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            for (Session session : SESSIONS.values()) {
                if (!session.dimension.equals(level.dimension())) continue;
                Entity self = level.getEntity(session.maid);
                Entity target = level.getEntity(session.target);
                finish(session, self instanceof EntityMaid maid ? maid : null, target);
            }
        }
        SESSIONS.clear();
        PARTICIPANTS.clear();
        GameLostAnimation.clearAll();
    }

    private static String classifyDeath(DamageSource source) {
        if (source.is(DamageTypes.DROWN)) return "death_drown";
        if (source.is(DamageTypeTags.IS_FIRE)) return "death_burn";
        if (source.is(DamageTypeTags.IS_PROJECTILE)) return "death_ranged";
        if (source.is(DamageTypes.FALL)) return "death_fall";
        return null;
    }

    public static void requestInteraction(EntityMaid maid, String type) {
        if (!VALID_INTERACTIONS.contains(type) || !(maid.level() instanceof ServerLevel level)
                || isMovementControlled(maid)) return;
        Entity target;
        if (type.endsWith("owner")) {
            target = maid.getOwner();
        } else {
            target = level.getEntitiesOfClass(EntityMaid.class, maid.getBoundingBox().inflate(16), other ->
                            other != maid && other.isTame() && availableForAutomaticInteraction(other))
                    .stream().min(Comparator.comparingDouble(maid::distanceToSqr)).orElse(null);
        }
        requestInteraction(maid, type, target);
    }

    static boolean requestFearHug(EntityMaid maid, FearHug.Pose pose, FearHug.Trigger trigger) {
        EntityMaid other = FearHug.nearest(maid, trigger);
        if (other == null || !requestInteraction(maid, pose.interaction, other)) return false;
        MaidReactionEvent.clearHugHits(maid);
        MaidReactionEvent.clearHugHits(other);
        return true;
    }

    private static boolean requestInteraction(EntityMaid maid, String type, Entity target) {
        FearHug.Pose pose = FearHug.Pose.of(type);
        if ((!VALID_INTERACTIONS.contains(type) && pose == null) || !(maid.level() instanceof ServerLevel level)
                || isMovementControlled(maid) || target == null || !target.isAlive()
                || target.level() != level || target == maid) return false;
        Session session = new Session(maid.getUUID(), type, target.getUUID(), level.dimension(), level.getGameTime());
        if (type.endsWith("_maid")) {
            if (!(target instanceof EntityMaid other) || isMovementControlled(other)
                    || !InteractionAnimationGuard.acquirePair(maid, other, session.token)) return false;
            if (pose != null) session.hug = new FearHug(pose, maid, other);
            PARTICIPANTS.put(session.target, session);
        } else if (!(target instanceof ServerPlayer owner) || owner.isSpectator() || !owner.getUUID().equals(maid.getOwnerUUID())
                || !InteractionAnimationGuard.acquire(maid, InteractionAnimationGuard.Kind.MAID_PAIR, session.token, owner.getUUID())) {
            return false;
        }
        SESSIONS.put(session.maid, session);
        PARTICIPANTS.put(session.maid, session);
        beginControl(maid);
        if (target instanceof EntityMaid other) beginControl(other);
        return true;
    }

    static void tryAutoInteraction(EntityMaid maid, ServerLevel level) {
        long now = level.getGameTime();
        if (now < maid.getPersistentData().getLong(MaidAnimationData.AUTO_INTERACTION_COOLDOWN)) return;
        boolean wantsPet = MaidAnimationData.autoPet(maid);
        boolean wantsHug = MaidAnimationData.autoHug(maid);
        if (!wantsPet && !wantsHug) return;
        // 两只女仆都进入冷却。第三只路过时不能借交换主客绕过任一方的等待时间。
        EntityMaid other = level.getEntitiesOfClass(EntityMaid.class, maid.getBoundingBox().inflate(8), candidate ->
                        candidate != maid && candidate.isTame() && availableForAutomaticInteraction(candidate)
                                && now >= candidate.getPersistentData().getLong(MaidAnimationData.AUTO_INTERACTION_COOLDOWN)
                                && (wantsPet && MaidAnimationData.autoPet(candidate)
                                || wantsHug && MaidAnimationData.autoHug(candidate)))
                .stream().min(Comparator.comparingDouble(maid::distanceToSqr)).orElse(null);
        if (other == null) return;
        boolean canPet = wantsPet && MaidAnimationData.autoPet(other);
        boolean canHug = wantsHug && MaidAnimationData.autoHug(other);
        boolean pet = canPet && (!canHug || maid.getRandom().nextBoolean());
        EntityMaid initiator = maid;
        EntityMaid target = other;
        if (pet && maid.getRandom().nextBoolean()) {
            initiator = other;
            target = maid;
        }
        if (requestInteraction(initiator, pet ? "pet_maid" : "hug_maid", target)) {
            long cooldown = now + 1200;
            maid.getPersistentData().putLong(MaidAnimationData.AUTO_INTERACTION_COOLDOWN, cooldown);
            other.getPersistentData().putLong(MaidAnimationData.AUTO_INTERACTION_COOLDOWN, cooldown);
        }
    }

    public static boolean participates(EntityMaid maid) {
        if (maid.level().isClientSide)
            return InteractionAnimationGuard.type(maid) == InteractionAnimationGuard.Kind.MAID_PAIR;
        Session session = PARTICIPANTS.get(maid.getUUID());
        return session != null && session.dimension.equals(maid.level().dimension());
    }

    public static boolean isMaidPairParticipant(EntityMaid maid) {
        return participates(maid) && (maid.level().isClientSide || PARTICIPANTS.get(maid.getUUID()).type.endsWith("_maid"));
    }

    public static boolean isHugging(EntityMaid maid) {
        if (maid.level().isClientSide) {
            String action = MaidAnimationData.activeAction(maid);
            return "hugtogether".equals(action) || ActionCatalog.fearHug(action);
        }
        Session session = PARTICIPANTS.get(maid.getUUID());
        return session != null && session.type.startsWith("hug_");
    }

    static boolean availableForAutomaticInteraction(EntityMaid maid) {
        return InteractionAnimationGuard.canAcquire(maid) && !InteractionAnimationGuard.protectedMaid(maid)
                && MaidAnimationData.activePriority(maid) < MaidAnimationData.PRIORITY_INJURED
                && !SustainedForceSessions.controlled(maid) && !SustainedForceSessions.deferPosture(maid)
                && !isMovementControlled(maid);
    }

    public static boolean isMovementControlled(EntityMaid maid) {
        return participates(maid) || PettingSession.controls(maid) || EarPullEvent.controls(maid) || StandingHandEvent.controls(maid)
                || HeartCircle.controls(maid) || GroomingSession.controls(maid);
    }

    static void tickSessions(ServerLevel level) {
        long now = level.getGameTime();
        for (Session session : SESSIONS.values()) {
            if (!session.dimension.equals(level.dimension())) continue;
            Entity selfEntity = level.getEntity(session.maid);
            Entity target = level.getEntity(session.target);
            if (!(selfEntity instanceof EntityMaid maid) || target == null || !maid.isAlive() || !target.isAlive()) {
                finish(session, selfEntity instanceof EntityMaid m ? m : null, target);
                continue;
            }
            if (!InteractionAnimationGuard.canAcquire(maid) || !session.token.equals(InteractionAnimationGuard.session(maid))
                    || target instanceof EntityMaid other && (!InteractionAnimationGuard.canAcquire(other)
                    || !session.token.equals(InteractionAnimationGuard.session(other)))
                    || target instanceof ServerPlayer owner && (owner.isSpectator() || !owner.getUUID().equals(maid.getOwnerUUID()))) {
                finish(session, maid, target);
                continue;
            }
            if (session.hug != null) {
                if (!(target instanceof EntityMaid other)
                        || !session.hug.tick(maid, other, session.token, now - session.created, now)) {
                    finish(session, maid, target);
                }
                continue;
            }
            if (session.started < 0) {
                if (now - session.created > 240) {
                    finish(session, maid, target);
                    continue;
                }
                face(maid, target);
                if (maid.distanceToSqr(target) > 0.8D * 0.8D) {
                    forceWalk(maid, target);
                    continue;
                }
                clearWalk(maid);
                face(maid, target);
                if (target instanceof EntityMaid targetMaid) face(targetMaid, maid);
                session.started = now;
                if (!beginSession(maid, target, session)) {
                    finish(session, maid, target);
                    continue;
                }
            }

            face(maid, target);
            MaidAnimationData.freeze(maid);
            if (target instanceof EntityMaid targetMaid) {
                face(targetMaid, maid);
                MaidAnimationData.freeze(targetMaid);
            }
            long elapsed = now - session.started;
            if (session.type.startsWith("pet_")) {
                if (elapsed >= 16 && !session.secondStage
                        && MaidAnimationData.requestBody(maid, "pet_other_head", 78,
                        MaidAnimationData.PRIORITY_INTERACTION, true)) {
                    session.secondStage = true;
                }
                if (target instanceof EntityMaid targetMaid && elapsed >= 64 && !session.targetHold
                        && MaidAnimationData.requestBody(targetMaid, "pet_reaction_hold", 30,
                        MaidAnimationData.PRIORITY_INTERACTION, true)) {
                    session.targetHold = true;
                }
            }
            if (elapsed >= 94 || maid.distanceToSqr(target) > 9.0D) {
                finish(session, maid, target);
            }
        }
    }

    private static boolean beginSession(EntityMaid maid, Entity target, Session session) {
        boolean hug = session.type.startsWith("hug_");
        String action = hug ? "hugtogether" : "pet_other_head_raise";
        int duration = MaidAnimationData.duration(action);
        String reaction = hug ? "hugtogether" : "pet_reaction";
        boolean started = target instanceof EntityMaid other
                ? BodyRequests.pair(maid, action, duration, other,
                reaction, MaidAnimationData.duration(reaction), session.token)
                : MaidAnimationData.requestBody(maid, action, duration, MaidAnimationData.PRIORITY_INTERACTION, true);
        if (started) HandItem.showBubble(maid, "bubble.moreanimation." + session.type + ".");
        return started;
    }

    static void forceWalk(EntityMaid maid, Entity target) {
        maid.setInSittingPose(false);
        maid.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
        maid.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new EntityTracker(target, true));
        // 原版对实体寻路时允许提前一格结束，近距离需要补完最后不足一格的路程。
        if (maid.distanceToSqr(target) <= 1.6D * 1.6D && Math.abs(target.getY() - maid.getY()) < .6D
                && maid.hasLineOfSight(target)) {
            if (!maid.getNavigation().isDone()) maid.getNavigation().stop();
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            maid.getMoveControl().setWantedPosition(target.getX(), target.getY(), target.getZ(), .65D);
            return;
        }
        maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                new WalkTarget(new EntityTracker(target, false), 0.8F, 0));
        if (maid.getNavigation().isDone() || maid.tickCount % 10 == 0) {
            maid.getNavigation().moveTo(maid.getNavigation().createPath(target, 0), .8D);
        }
    }

    private static void clearWalk(EntityMaid maid) {
        maid.getNavigation().stop();
        maid.getBrain().eraseMemory(MemoryModuleType.PATH);
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        maid.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
    }

    private static void face(EntityMaid maid, Entity target) {
        maid.getLookControl().setLookAt(target, 180.0F, 180.0F);
        double dx = target.getX() - maid.getX();
        double dz = target.getZ() - maid.getZ();
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0F);
        maid.setYRot(yaw);
        maid.setYHeadRot(yaw);
        maid.setYBodyRot(yaw);
    }

    static void beginControl(EntityMaid maid) {
        // 主人保持比心再靠近时，这次会面已由比心接管。退出后不再补播一次迎接鞠躬。
        if (HeartCircle.controls(maid)) maid.getPersistentData().putBoolean(BOW_INSIDE, true);
        if (!maid.getPersistentData().getBoolean(CONTROL_ACTIVE)) {
            boolean afterLift = LiftSeat.transfer(maid);
            boolean restoreSeat = takeBowSeat(maid) || afterLift || maid.isMaidInSittingPose();
            maid.getPersistentData().putBoolean(CONTROL_WAS_SITTING, restoreSeat);
            maid.getPersistentData().putBoolean(CONTROL_ACTIVE, true);
        }
        clearWalk(maid);
    }

    static void endControl(EntityMaid maid) {
        clearWalk(maid);
        if (maid.getPersistentData().getBoolean(CONTROL_ACTIVE)) {
            maid.setInSittingPose(maid.getPersistentData().getBoolean(CONTROL_WAS_SITTING));
        }
        maid.getPersistentData().remove(CONTROL_ACTIVE);
        maid.getPersistentData().remove(CONTROL_WAS_SITTING);
    }

    private static void finish(Session session, EntityMaid maid, Entity target) {
        if (!SESSIONS.remove(session.maid, session)) return;
        PARTICIPANTS.remove(session.maid, session);
        PARTICIPANTS.remove(session.target, session);
        boolean own = InteractionAnimationGuard.release(session.maid, session.token);
        boolean ownOther = session.type.endsWith("_maid") && InteractionAnimationGuard.release(session.target, session.token);
        if (own && maid != null) {
            stopInteractionAction(maid);
            endControl(maid);
        }
        if (ownOther && target instanceof EntityMaid other) {
            stopInteractionAction(other);
            endControl(other);
        }
    }

    private static void stopInteractionAction(EntityMaid maid) {
        if (ActionCatalog.has(MaidAnimationData.activeAction(maid), ActionCatalog.Trait.PAIR)) {
            MaidAnimationData.stop(maid);
        }
    }

    public static void cancelSessionsFor(EntityMaid involved) {
        if (!(involved.level() instanceof ServerLevel level)) return;
        Session session = PARTICIPANTS.get(involved.getUUID());
        if (session == null || !session.dimension.equals(level.dimension())) return;
        Entity self = level.getEntity(session.maid);
        Entity target = level.getEntity(session.target);
        finish(session, self instanceof EntityMaid maid ? maid : null, target);
    }

    private static final class Session {
        private final UUID token = UUID.randomUUID();
        private final UUID maid;
        private final String type;
        private final UUID target;
        private final ResourceKey<Level> dimension;
        private final long created;
        private long started = -1;
        private boolean secondStage;
        private boolean targetHold;
        private FearHug hug;

        private Session(UUID maid, String type, UUID target, ResourceKey<Level> dimension, long created) {
            this.maid = maid;
            this.type = type;
            this.target = target;
            this.dimension = dimension;
            this.created = created;
        }
    }
}
