package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.GameLostAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 成就与恐惧共用一次性发布入口，只保存小型临时事件状态。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class MaidAmbientReactionEvent {
    public static final String CLAP = "achievement_clap", TERRIFIED = "terrified";
    public static final int CLAP_TICKS = 92, TERRIFIED_TICKS = 100, AIM_TICKS = 100;
    public static final int EVENT_PRIORITY = 15;
    public static final double EVENT_RANGE = 10, AIM_RANGE = 8;
    public static final TagKey<Item> THREAT_WEAPONS = TagKey.create(Registries.ITEM,
            ModResources.id("threat_weapons"));
    private static final Map<ResourceKey<Level>, State> LEVELS = new HashMap<>();

    private static final class State {
        final Map<UUID, PendingFear> pending = new HashMap<>();
        final Set<UUID> deaths = new LinkedHashSet<>();
        final Map<UUID, Aim> aims = new HashMap<>();
        final Map<UUID, Earned> advancements = new HashMap<>();
    }

    private static final class Aim {
        UUID target;
        int ticks;
        long lastTick = Long.MIN_VALUE;
        boolean consumed;

        boolean update(UUID current, long now) {
            if (lastTick == now) return false;
            if (!Objects.equals(target, current) || lastTick != now - 1) {
                target = current;
                ticks = 0;
                consumed = false;
            }
            lastTick = now;
            if (consumed || current == null) return false;
            ticks = Math.min(AIM_TICKS, ticks + 1);
            return ticks >= AIM_TICKS;
        }
    }

    /**
     * 一只女仆最多等当前这一段恐惧播完，不保存实体或世界引用。
     */
    private record PendingFear(UUID owner, String reason, Vec3 origin, long previousStart) {
    }

    private static final class Earned {
        long tick = Long.MIN_VALUE;
        final Set<ResourceLocation> ids = new HashSet<>();

        boolean first(ResourceLocation id, long now) {
            if (tick != now) {
                tick = now;
                ids.clear();
            }
            return ids.add(id);
        }
    }

    private MaidAmbientReactionEvent() {
    }

    public static boolean isReaction(String action) {
        return CLAP.equals(action) || TERRIFIED.equals(action);
    }

    /**
     * 已经开始的恐惧只在真实安全或互动状态变化时中止，不把工作时段和普通挥手当成打断。
     */
    private static boolean activeSafety(EntityMaid maid) {
        return maid != null && !maid.level().isClientSide() && maid.isAlive() && !maid.isRemoved()
                && !maid.isSleeping() && !maid.isPassenger() && !maid.isVehicle()
                && maid.getTarget() == null && !maid.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && !BrokenLegEvent.isMovementSlowed(maid)
                && maid.getHealth() >= maid.getMaxHealth() * .3f && !GameLostAnimation.isRestrained(maid)
                && !MaidAnimationData.isTailInteractionActive(maid) && !MaidAnimationData.isFaceInteractionActive(maid)
                && !StandingHandEvent.controls(maid) && !GroomingSession.controls(maid)
                && !MaidInteractionEvent.isMovementControlled(maid) && !HugAnimationEvent.isHandHoldConflict(maid)
                && !InteractionAnimationGuard.protectedMaid(maid);
    }

    /**
     * 按实际占用准入，不把工作任务配置和工作时段视为正在执行工作。
     */
    private static boolean startAllowed(EntityMaid maid) {
        return activeSafety(maid) && maid.hurtTime == 0 && maid.animationId == 0
                && !maid.isUsingItem() && !maid.swinging;
    }

    /**
     * 只给明确的日常动作让位；真实互动及安全动作不靠提高恐惧优先级压过去。
     */
    public static boolean ordinaryBody(String action, int priority) {
        if (priority >= MaidAnimationData.PRIORITY_INJURED) return false;
        if (TERRIFIED.equals(action)) return false;
        if ("maid_bow".equals(action) || "kneel_bow".equals(action) || "refuse".equals(action)) return true;
        if (priority > MaidAnimationData.PRIORITY_MANUAL) return false;
        // 使用正式候选池覆盖全部普通随机动作，避免只列已见到的几个字符串。
        for (List<String> pool : MaidAnimationData.ACTIONS.values()) if (pool.contains(action)) return true;
        return switch (action) {
            case "animation.wine_fox.lean_look_left", "animation.wine_fox.lean_look_right",
                 "circledance", "!??!", "selfpullear", "achievement_clap", "sit2", "come2",
                 "ha", "tastetail", "eattail", "weidu", "tailcircle", "dance1", "CLEANTAIL",
                 "lips", "beg2", "watchtombstone" -> true;
            default -> false;
        };
    }

    public static boolean isFearPlaying(EntityMaid maid) {
        return MaidAnimationData.isActive(maid, TERRIFIED);
    }

    /**
     * 共用入口只拦日常覆盖或自身重启，不吞掉死亡、受伤和真实互动。
     */
    public static boolean blocksBodyRequest(EntityMaid maid, String action, int priority) {
        return isFearPlaying(maid) && (TERRIFIED.equals(action) || ordinaryBody(action, priority));
    }

    public static boolean canReplaceOrdinary(EntityMaid maid, String action, int priority) {
        return TERRIFIED.equals(action) && priority >= EVENT_PRIORITY
                && ordinaryBody(MaidAnimationData.activeAction(maid), MaidAnimationData.activePriority(maid));
    }

    public static boolean canStart(EntityMaid maid, String action, String reason) {
        if (!isReaction(action) || !startAllowed(maid)) return false;
        String active = MaidAnimationData.activeAction(maid);
        int priority = priority(reason);
        boolean replace = canReplaceOrdinary(maid, action, priority);
        if (!active.isEmpty() && !replace && !(ActionCatalog.seatedBase(active)
                && MaidAnimationData.activePriority(maid) <= MaidAnimationData.PRIORITY_RANDOM)) return false;
        if ("RANDOM_IDLE".equals(reason) && (maid.isOrderedToSit() || maid.isMaidInSittingPose()
                || !maid.onGround() || maid.isInWaterOrBubble() || maid.isLeashed() || maid.isBegging()
                || !maid.getNavigation().isDone() || maid.getDeltaMovement().horizontalDistanceSqr() > .0009))
            return false;
        return InteractionAnimationGuard.permitsBody(maid, action, priority)
                && (replace || MaidAnimationData.activePriority(maid) <= priority);
    }

    private static int priority(String reason) {
        return "MANUAL".equals(reason) ? MaidAnimationData.PRIORITY_MANUAL
                : "RANDOM_IDLE".equals(reason) ? MaidAnimationData.PRIORITY_RANDOM : EVENT_PRIORITY;
    }

    public static boolean tryStart(EntityMaid maid, String action, String reason) {
        if (!canStart(maid, action, reason)) return false;
        boolean started = MaidAnimationData.start(maid, action, CLAP.equals(action) ? CLAP_TICKS : TERRIFIED_TICKS,
                priority(reason), false);
        if (started && TERRIFIED.equals(action)) MaidInteractionEvent.finishBowForReaction(maid);
        return started;
    }

    private static boolean ownedBy(EntityMaid maid, ServerPlayer owner) {
        return owner.isAlive() && !owner.isSpectator() && owner.level() == maid.level()
                && owner.getUUID().equals(maid.getOwnerUUID());
    }

    /**
     * 新事件已播放或登记到唯一待播槽才算接受；没有按时间拒绝事件的冷却。
     */
    private static boolean requestFear(EntityMaid maid, ServerPlayer owner, String reason, Vec3 origin) {
        if (!ownedBy(maid, owner) || !activeSafety(maid)) return false;
        if (!isFearPlaying(maid)) return canStart(maid, TERRIFIED, reason) && tryStart(maid, TERRIFIED, reason);
        State state = LEVELS.computeIfAbsent(maid.level().dimension(), ignored -> new State());
        PendingFear old = state.pending.get(maid.getUUID());
        // 目睹死亡已经独立成立，不因随后移开武器而被瞄准清理一起取消。
        if (old == null || "WITNESSED_DEATH".equals(reason) && "WEAPON_AIM".equals(old.reason()))
            state.pending.put(maid.getUUID(), new PendingFear(owner.getUUID(), reason, origin,
                    MaidAnimationData.activeStart(maid)));
        return true;
    }

    private static void clearAim(State state, UUID owner) {
        if (state == null) return;
        state.aims.remove(owner);
        state.pending.values().removeIf(p -> p.owner().equals(owner) && "WEAPON_AIM".equals(p.reason()));
    }

    /**
     * 由已有女仆轮询调用；待播只接当前恐惧自然结束，不跨真实互动和失效状态。
     */
    public static void serverTick(EntityMaid maid) {
        if (maid.level().isClientSide()) return;
        boolean safe = activeSafety(maid);
        String active = MaidAnimationData.activeAction(maid);
        if (TERRIFIED.equals(active) && !safe || CLAP.equals(active) && !startAllowed(maid))
            MaidAnimationData.stop(maid);
        State state = LEVELS.get(maid.level().dimension());
        if (state == null) return;
        PendingFear pending = state.pending.get(maid.getUUID());
        if (pending == null) return;
        if (!safe || !(maid.getOwner() instanceof ServerPlayer owner) || !ownedBy(maid, owner)
                || !pending.owner().equals(owner.getUUID())
                || maid.position().distanceToSqr(pending.origin()) > EVENT_RANGE * EVENT_RANGE
                || "WEAPON_AIM".equals(pending.reason()) &&
                (!(isWeapon(owner.getMainHandItem()) || isWeapon(owner.getOffhandItem())) || aimedMaid(owner) != maid)) {
            state.pending.remove(maid.getUUID());
            return;
        }
        if (isFearPlaying(maid)) {
            if (MaidAnimationData.activeStart(maid) != pending.previousStart()) state.pending.remove(maid.getUUID());
            return;
        }
        // 提前中断或新的高优先动作会作废旧事件，不能等互动结束以后补播。
        if (maid.level().getGameTime() < pending.previousStart() + TERRIFIED_TICKS
                || !active.isEmpty() && !ordinaryBody(active, MaidAnimationData.activePriority(maid))) {
            state.pending.remove(maid.getUUID());
            return;
        }
        // 普通使用物品或挥手的准入暂未恢复时保留唯一已接受事件，不空转发包。
        if (canStart(maid, TERRIFIED, pending.reason()) && tryStart(maid, TERRIFIED, pending.reason()))
            state.pending.remove(maid.getUUID());
    }

    @SubscribeEvent
    public static void earned(AdvancementEvent.AdvancementEarnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive()) return;
        ServerLevel level = player.serverLevel();
        State state = LEVELS.computeIfAbsent(level.dimension(), ignored -> new State());
        if (!state.advancements.computeIfAbsent(player.getUUID(), ignored -> new Earned())
                .first(event.getAdvancement().id(), level.getGameTime())) return;
        for (EntityMaid maid : level.getEntitiesOfClass(EntityMaid.class, player.getBoundingBox().inflate(EVENT_RANGE),
                m -> m.distanceToSqr(player) <= EVENT_RANGE * EVENT_RANGE)) {
            tryStart(maid, CLAP, "ADVANCEMENT");
        }
    }

    /**
     * 原生武器类别、Forge 工具能力及可扩展标签，不枚举物品名称。
     */
    public static boolean isWeapon(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Item item = stack.getItem();
        return item instanceof SwordItem || item instanceof AxeItem || item instanceof ProjectileWeaponItem
                || item instanceof TridentItem || stack.canPerformAction(ItemAbilities.SWORD_SWEEP)
                || stack.canPerformAction(ItemAbilities.AXE_DIG) || stack.canPerformAction(ItemAbilities.TRIDENT_THROW)
                || stack.is(THREAT_WEAPONS);
    }

    @SubscribeEvent
    public static void aiming(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        State existing = LEVELS.get(player.level().dimension());
        if (!player.isAlive() || player.isSpectator()
                || !(isWeapon(player.getMainHandItem()) || isWeapon(player.getOffhandItem()))) {
            clearAim(existing, player.getUUID());
            return;
        }
        EntityMaid maid = aimedMaid(player);
        if (maid == null || !ownedBy(maid, player)) {
            clearAim(existing, player.getUUID());
            return;
        }
        State state = LEVELS.computeIfAbsent(player.level().dimension(), ignored -> new State());
        Aim aim = state.aims.get(player.getUUID());
        long now = player.level().getGameTime();
        if (aim != null && (!maid.getUUID().equals(aim.target) || aim.lastTick < now - 1)) {
            clearAim(state, player.getUUID());
            aim = null;
        }
        if (aim == null) {
            aim = new Aim();
            state.aims.put(player.getUUID(), aim);
        }
        if (aim.update(maid.getUUID(), now) && requestFear(maid, player, "WEAPON_AIM", maid.position()))
            aim.consumed = true;
    }

    /**
     * 取服务器视线的首个可命中实体；方块或其他实体会挡住后面的女仆。
     */
    public static EntityMaid aimedMaid(ServerPlayer player) {
        Vec3 start = player.getEyePosition(), end = start.add(player.getLookAngle().scale(AIM_RANGE));
        var block = player.level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (block.getType() != HitResult.Type.MISS) end = block.getLocation();
        double closest = start.distanceToSqr(end);
        Entity nearest = null;
        AABB search = new AABB(start, end).inflate(.3);
        for (Entity entity : player.level().getEntities(player, search,
                e -> e.isAlive() && e.isPickable() && !e.isSpectator() && !e.isPassengerOfSameVehicle(player))) {
            AABB box = entity.getBoundingBox().inflate(Math.max(.05, entity.getPickRadius()));
            var hit = box.clip(start, end);
            double distance = box.contains(start) ? 0 : hit.isPresent() ? start.distanceToSqr(hit.get()) : Double.POSITIVE_INFINITY;
            if (distance < closest) {
                closest = distance;
                nearest = entity;
            }
        }
        return nearest instanceof EntityMaid maid && maid.distanceToSqr(player) <= AIM_RANGE * AIM_RANGE ? maid : null;
    }

    /**
     * 死亡流程确认成功后统一仲裁，取消死亡不会提前产生恐惧或高血量击杀反馈。
     */
    public static void confirmedDeath(LivingEntity victim, DamageSource source) {
        if (!(victim.level() instanceof ServerLevel level)) return;
        forgetTarget(victim);
        if (!(source.getEntity() instanceof ServerPlayer killer) || killer.level() != level) return;
        Entity direct = source.getDirectEntity();
        if (direct != killer && !(direct instanceof Projectile projectile && projectile.getOwner() == killer)) return;
        boolean peaceful = victim instanceof Mob mob && !(victim instanceof Enemy)
                && victim.getType().getCategory() != MobCategory.MONSTER && mob.getTarget() == null;
        boolean impressive = victim.getMaxHealth() > MoodVisualConfig
                .getChijingKillMaxHealthThreshold();
        if (!peaceful && !impressive) return;
        State state = LEVELS.computeIfAbsent(level.dimension(), ignored -> new State());
        // 只按死亡实体身份去重，容量固定；这不是阻止下一次独立死亡的时间冷却。
        if (!state.deaths.add(victim.getUUID())) return;
        if (state.deaths.size() > 128) state.deaths.remove(state.deaths.iterator().next());
        for (EntityMaid maid : level.getEntitiesOfClass(EntityMaid.class, victim.getBoundingBox().inflate(EVENT_RANGE),
                m -> m != victim && ownedBy(m, killer) && m.distanceToSqr(victim) <= EVENT_RANGE * EVENT_RANGE)) {
            Vec3 toward = victim.getBoundingBox().getCenter().subtract(maid.getEyePosition());
            if (toward.lengthSqr() > .0001 && Vec3.directionFromRotation(maid.getXRot(), maid.yHeadRot)
                    .dot(toward.normalize()) < -.15) continue;
            if (!maid.hasLineOfSight(victim)) continue;
            if (peaceful) requestFear(maid, killer, "WITNESSED_DEATH", victim.position());
            // 同一次死亡先处理原有身体反应；吃惊通过唯一表情待播槽等冲突片段完成。
            if (impressive) MaidAnimationData.requestEventExpression(maid, "chijing", "HIGH_HEALTH_KILL");
        }
    }

    private static void forgetPlayer(UUID player) {
        for (State state : LEVELS.values()) {
            clearAim(state, player);
            state.advancements.remove(player);
            state.pending.values().removeIf(p -> p.owner().equals(player));
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        forgetPlayer(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        forgetPlayer(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        forgetTarget(event.getEntity());
    }

    private static void forgetTarget(Entity entity) {
        if (entity instanceof ServerPlayer player) {
            forgetPlayer(player.getUUID());
        } else if (entity instanceof EntityMaid maid) {
            State state = LEVELS.get(maid.level().dimension());
            if (state == null) return;
            state.pending.remove(maid.getUUID());
            state.aims.values().removeIf(aim -> maid.getUUID().equals(aim.target));
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) LEVELS.remove(level.dimension());
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        LEVELS.clear();
    }
}
