package com.github.JumDa5he.moreanimation.moodvfx;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.animation.MaidRetchTriggers;
import com.github.JumDa5he.moreanimation.compat.event.ConfirmedMaidDeathEvent;
import com.github.tartaricacid.touhoulittlemaid.api.block.IMaidEdibleBlock;
import com.github.tartaricacid.touhoulittlemaid.api.event.MaidAttackEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 攻击与成功进食只在服务端登记，临时表不强引用女仆或世界。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class MaidMoodGameplayEvents {
    private record MaidKey(ResourceKey<Level> dimension, UUID uuid) {
    }

    private static final class AttackCount {
        final int entityId;
        final WeakReference<EntityMaid> entity;
        final UUID owner;
        int count;

        AttackCount(EntityMaid maid, UUID owner) {
            entityId = maid.getId();
            entity = new WeakReference<>(maid);
            this.owner = owner;
        }
    }

    private static final class FoodScope {
        final MaidKey maid;
        final int entityId;
        int consumed;
        int blacklisted;

        FoodScope(EntityMaid maid) {
            this.maid = key(maid);
            entityId = maid.getId();
        }

        boolean matches(EntityMaid value) {
            return entityId == value.getId() && maid.equals(key(value));
        }
    }

    private static final Map<MaidKey, AttackCount> ATTACKS = new HashMap<>();
    private static final Set<Event> SEEN_EVENTS = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<Projectile, Set<UUID>> PROJECTILE_HITS = new WeakHashMap<>();
    private static final ThreadLocal<ArrayDeque<FoodScope>> FOOD_SCOPES = new ThreadLocal<>();

    private MaidMoodGameplayEvents() {
    }

    private static MaidKey key(EntityMaid maid) {
        return new MaidKey(maid.level().dimension(), maid.getUUID());
    }

    private static boolean valid(EntityMaid maid) {
        return maid != null && maid.level() instanceof ServerLevel && maid.isAlive() && !maid.isRemoved();
    }

    private static boolean validOwner(EntityMaid maid, ServerPlayer player) {
        return valid(maid) && player.level() == maid.level() && player.isAlive() && !player.isSpectator()
                && player.getUUID().equals(maid.getOwnerUUID());
    }

    /**
     * 近战只从玩家攻击入口计数，受保护取消的攻击也保留，后续伤害链不重复登记。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void ownerAttack(AttackEntityEvent event) {
        if (com.github.JumDa5he.moreanimation.sack.SackInteractions.isPackingAttack(event)) return;
        if (!(event.getEntity() instanceof ServerPlayer owner)
                || !(event.getTarget() instanceof EntityMaid maid) || !validOwner(maid, owner)
                || !SEEN_EVENTS.add(event)) return;
        countAttack(maid, owner);
    }

    /**
     * 投射物不经过近战事件；同一投射物对同一女仆只登记一次命中。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void ownerProjectileAttack(MaidAttackEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer owner)
                || !(event.getSource().getDirectEntity() instanceof Projectile projectile)) return;
        EntityMaid maid = event.getMaid();
        if (!validOwner(maid, owner) || !SEEN_EVENTS.add(event)
                || !PROJECTILE_HITS.computeIfAbsent(projectile, ignored -> new HashSet<>()).add(maid.getUUID())) return;
        countAttack(maid, owner);
    }

    private static void countAttack(EntityMaid maid, ServerPlayer owner) {
        MaidKey key = key(maid);
        AttackCount entry = ATTACKS.get(key);
        if (entry == null || entry.entity.get() != maid || !entry.owner.equals(owner.getUUID())) {
            entry = new AttackCount(maid, owner.getUUID());
            ATTACKS.put(key, entry);
        }
        if (++entry.count >= 10) {
            entry.count = 0;
            MoodVisualController.ownerAttackMilestone(maid);
        }
    }

    /**
     * 只接受食物实际扣除后的单位数，不监听开始进食、库存变化或剩余栈是否为空。
     */
    public static void foodConsumed(EntityMaid maid, ItemStack beforeFood, int units) {
        if (!valid(maid) || units <= 0) return;
        recordFood(maid, units, MaidFoodRules.isBlacklistedConsumedFood(maid, beforeFood) ? units : 0);
    }

    private static void recordFood(EntityMaid maid, int units, int blacklisted) {
        if (!valid(maid) || units <= 0) return;
        ArrayDeque<FoodScope> scopes = FOOD_SCOPES.get();
        if (scopes != null) {
            for (FoodScope scope : scopes) {
                if (scope.matches(maid)) {
                    scope.consumed += units;
                    scope.blacklisted += blacklisted;
                    return;
                }
            }
        }
        // 同一消费作用域中难受优先，不用普通进食晴天覆盖黑名单反应。
        if (blacklisted > 0) {
            MaidRetchTriggers.blacklistedFoodEaten(maid, blacklisted);
            for (int i = 0; i < blacklisted; i++)
                MaidAnimationData.requestEventExpression(maid, "nanshou", "BLACKLIST_EAT");
            return;
        }
        for (int i = 0; i < units; i++) MoodVisualController.foodConsumed(maid);
    }

    /**
     * 偷吃以本体消费结果为准；内部已经吃掉的食物不会再额外补算。
     */
    public static boolean consumeBlock(IMaidEdibleBlock edible, EntityMaid maid, BlockPos pos, BlockState state) {
        if (!valid(maid)) return edible.consume(maid, pos, state);
        ArrayDeque<FoodScope> scopes = FOOD_SCOPES.get();
        if (scopes == null) {
            scopes = new ArrayDeque<>();
            FOOD_SCOPES.set(scopes);
        }
        FoodScope scope = new FoodScope(maid);
        // 没有可靠的方块物品映射时，不根据名称猜测黑名单。
        ItemStack beforeFood = state.getBlock().asItem() instanceof BlockItem item && item.getBlock() == state.getBlock()
                ? new ItemStack(item) : ItemStack.EMPTY;
        scopes.push(scope);
        boolean result = false;
        try {
            result = edible.consume(maid, pos, state);
            return result;
        } finally {
            scopes.pop();
            if (scopes.isEmpty()) FOOD_SCOPES.remove();
            // 异常也先撤销作用域；只保留此前已经完成的真实食物消耗。
            int units = scope.consumed > 0 ? scope.consumed : result ? 1 : 0;
            int blacklisted = scope.consumed > 0 ? scope.blacklisted
                    : result && MaidFoodRules.isBlacklistedConsumedFood(maid, beforeFood) ? 1 : 0;
            recordFood(maid, units, blacklisted);
        }
    }

    public static void clear(EntityMaid maid) {
        MaidKey key = key(maid);
        AttackCount entry = ATTACKS.get(key);
        if (entry != null && entry.entity.get() == maid) ATTACKS.remove(key);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof EntityMaid maid) {
            clear(maid);
            PROJECTILE_HITS.values().forEach(hits -> hits.remove(maid.getUUID()));
        } else if (event.getEntity() instanceof Projectile projectile) {
            PROJECTILE_HITS.remove(projectile);
        }
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        clear(event.maid());
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ATTACKS.keySet().removeIf(key -> key.dimension().equals(level.dimension()));
        PROJECTILE_HITS.keySet().removeIf(projectile -> projectile.level() == level);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        ATTACKS.clear();
        SEEN_EVENTS.clear();
        PROJECTILE_HITS.clear();
        FOOD_SCOPES.remove();
    }
}
