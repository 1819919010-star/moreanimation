package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 只记录已成功施加的有害效果与真实攻击惊醒，不持有实体或世界引用。
 */
@Mod.EventBusSubscriber(modid = "moreanimation")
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
     * 在真正写入效果表并完成新增回调后调用，续时及等级更新不经过此入口。
     */
    public static void effectAdded(EntityMaid maid, MobEffectInstance instance) {
        MobEffect effect = instance.getEffect();
        if (!valid(maid) || effect.getCategory() != MobEffectCategory.HARMFUL
                || maid.getEffect(effect) != instance || effect.isInstantenous()) return;
        // 本体只有旧效果为空才进入新增回调；同一 tick 内移除再施加也已经是新持续期。
        ResourceLocation id = ForgeRegistries.MOB_EFFECTS.getKey(effect);
        State previous = STATES.get(key(maid));
        if (previous != null && previous.entityId == maid.getId()) previous.reactedEffects.remove(id);
        reactToEffect(maid, effect, true);
    }

    /**
     * 瞬时有害效果必须实际生效，不能把一次被取消的魔法伤害算成药水反应。
     */
    public static void instantEffectApplied(EntityMaid maid, MobEffect effect) {
        if (!valid(maid) || effect.getCategory() != MobEffectCategory.HARMFUL || !effect.isInstantenous()) return;
        reactToEffect(maid, effect, maid.hasEffect(effect));
    }

    private static void reactToEffect(EntityMaid maid, MobEffect effect, boolean persistent) {
        ResourceLocation id = ForgeRegistries.MOB_EFFECTS.getKey(effect);
        if (id == null) return;
        if (persistent && !state(maid).reactedEffects.add(id)) return;
        MaidAnimationData.requestEventExpression(maid, "miyan", "HARMFUL_EFFECT");
    }

    /**
     * 只在删除完成后核对最终效果表；取消移除或取消到期不会提前重新武装。
     */
    public static void reconcileEffects(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel)) return;
        State state = STATES.get(key(maid));
        if (state == null || state.entityId != maid.getId()) return;
        state.reactedEffects.removeIf(id -> {
            MobEffect effect = ForgeRegistries.MOB_EFFECTS.getValue(id);
            return effect == null || !maid.hasEffect(effect);
        });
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
     * 这一轮攻击惊醒不给普通每日起床晴天；不影响后续正常睡眠周期。
     */
    public static boolean suppressWakeSunny(EntityMaid maid) {
        State state = STATES.get(key(maid));
        if (state == null || state.entityId != maid.getId()) return false;
        long now = maid.level().getGameTime();
        return state.pendingAttackWake || state.attackWakeAt != Long.MIN_VALUE
                && now >= state.attackWakeAt && now - state.attackWakeAt <= 2;
    }

    /**
     * 复用已有女仆轮询，等本次伤害链结束后才把惊醒反应交给统一待播槽。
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
            if (!maid.isSleeping())
                MaidAnimationData.requestEventExpression(maid, "nanshou", "ATTACK_WAKE");
        }
        long now = maid.level().getGameTime();
        if (state.reactedEffects.isEmpty() && !state.pendingAttackWake
                && (state.attackWakeAt == Long.MIN_VALUE || now - state.attackWakeAt > 2)) STATES.remove(key);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) STATES.remove(key(maid));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        STATES.remove(key(event.maid()));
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
