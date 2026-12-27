package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 只记录成功施加的有害效果和真实攻击惊醒，不持有实体或世界引用。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class EmotionStatusEvents {
    private record MaidKey(ResourceKey<Level> dimension, UUID uuid) {
    }

    private static final class State {
        final int entityId;
        final Set<ResourceLocation> reactedEffects = new HashSet<>();
        long attackWakeAt = Long.MIN_VALUE;
        boolean pendingAttackWake;

        State(EntityMaid maid) {
            entityId = maid.getId();
        }
    }

    private static final Map<MaidKey, State> STATES = new HashMap<>();

    private EmotionStatusEvents() {
    }

    private static MaidKey key(EntityMaid maid) {
        return new MaidKey(maid.level().dimension(), maid.getUUID());
    }

    private static boolean valid(EntityMaid maid) {
        return maid.level() instanceof ServerLevel && maid.isAlive() && !maid.isRemoved();
    }

    private static State state(EntityMaid maid) {
        MaidKey key = key(maid);
        State state = STATES.get(key);
        if (state == null || state.entityId != maid.getId()) {
            state = new State(maid);
            STATES.put(key, state);
        }
        return state;
    }

    /**
     * 真正写入效果表后才结算，续时和等级更新不会进入新增回调。
     */
    public static void effectAdded(EntityMaid maid, MobEffectInstance instance) {
        Holder<MobEffect> holder = instance.getEffect();
        MobEffect effect = holder.value();
        if (!valid(maid) || effect.getCategory() != MobEffectCategory.HARMFUL
                || maid.getEffect(holder) != instance || effect.isInstantenous()) return;
        ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
        if (id == null) return;
        // 新增回调确认旧效果已不存在，同一刻移除再施加也属于新持续期。
        State previous = STATES.get(key(maid));
        if (previous != null && previous.entityId == maid.getId()) previous.reactedEffects.remove(id);
        reactToEffect(maid, effect, true);
    }

    /**
     * 标准瞬时有害效果仅在实际伤害成功时结算，不把取消的伤害当成药水反应。
     */
    public static void instantEffectApplied(EntityMaid maid, MobEffect effect) {
        if (!valid(maid) || effect.getCategory() != MobEffectCategory.HARMFUL || !effect.isInstantenous()) return;
        boolean persistent = maid.getActiveEffects().stream().anyMatch(instance -> instance.getEffect().value() == effect);
        reactToEffect(maid, effect, persistent);
    }

    private static void reactToEffect(EntityMaid maid, MobEffect effect, boolean persistent) {
        ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
        if (id == null || persistent && !state(maid).reactedEffects.add(id)) return;
        MaidAnimationData.requestEventExpression(maid, "miyan", "HARMFUL_EFFECT");
    }

    /**
     * 删除完成后才核对实际效果表，取消移除或到期不会提前重新武装。
     */
    public static void reconcileEffects(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel)) return;
        State state = STATES.get(key(maid));
        if (state == null || state.entityId != maid.getId()) return;
        state.reactedEffects.removeIf(id -> !BuiltInRegistries.MOB_EFFECT
                .getHolder(ResourceKey.create(Registries.MOB_EFFECT, id)).map(maid::hasEffect).orElse(false));
    }

    /**
     * 仅由伤害流程中的实际睡眠退出调用，不自行起床或触碰床位与被子。
     */
    public static void attackedAwake(EntityMaid maid) {
        if (!valid(maid) || maid.isSleeping()) return;
        State state = state(maid);
        state.attackWakeAt = maid.level().getGameTime();
        state.pendingAttackWake = true;
    }

    /**
     * 本轮攻击惊醒不产生普通每日起床晴天，后续正常睡眠周期不受影响。
     */
    public static boolean suppressWakeSunny(EntityMaid maid) {
        State state = STATES.get(key(maid));
        if (state == null || state.entityId != maid.getId()) return false;
        long now = maid.level().getGameTime();
        return state.pendingAttackWake || state.attackWakeAt != Long.MIN_VALUE
                && now >= state.attackWakeAt && now - state.attackWakeAt <= 2;
    }

    /**
     * 复用女仆轮询，等伤害链结束后再提交唯一待播槽。
     */
    public static void serverTick(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel)) return;
        MaidKey key = key(maid);
        State state = STATES.get(key);
        if (state == null) return;
        if (!valid(maid) || state.entityId != maid.getId()) {
            STATES.remove(key);
            return;
        }
        reconcileEffects(maid);
        if (state.pendingAttackWake) {
            state.pendingAttackWake = false;
            if (!maid.isSleeping()) MaidAnimationData.requestEventExpression(maid, "nanshou", "ATTACK_WAKE");
        }
        long now = maid.level().getGameTime();
        if (state.reactedEffects.isEmpty() && !state.pendingAttackWake
                && (state.attackWakeAt == Long.MIN_VALUE || now - state.attackWakeAt > 2)) STATES.remove(key);
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        forget(event.maid());
    }

    private static void forget(EntityMaid maid) {
        if (!maid.level().isClientSide()) STATES.remove(key(maid));
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) forget(maid);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level)
            STATES.keySet().removeIf(key -> key.dimension().equals(level.dimension()));
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        STATES.clear();
    }
}
