package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.collision.SustainedForceSessions;
import com.github.JumDa5he.moreanimation.compat.event.MaidAmbientReactionEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 两种来源共用女仆自己的待播次数，随实体存档，只有服务端成功开始动作才扣除。 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class MaidRetchTriggers {
    private static final int MEAL_THRESHOLD = 5;
    private static final String FOOD_REMAINDER = "moreanimation_retch_food_remainder";
    private static final String PENDING = "moreanimation_retch_pending";
    private static final String NAUSEA_RECORDED = "moreanimation_retch_nausea_recorded";

    private MaidRetchTriggers() {}

    public static void blacklistedFoodEaten(EntityMaid maid, int units) {
        if (units <= 0 || !(maid.level() instanceof ServerLevel)) return;
        CompoundTag data = maid.getPersistentData();
        long total = (long) data.getInt(FOOD_REMAINDER) + units;
        data.putInt(FOOD_REMAINDER, (int) (total % MEAL_THRESHOLD));
        if (total >= MEAL_THRESHOLD) enqueue(data, total / MEAL_THRESHOLD);
    }

    private static void enqueue(CompoundTag data, long count) {
        data.putLong(PENDING, data.getLong(PENDING) + count);
    }

    static boolean hasPending(EntityMaid maid) {
        return maid.getPersistentData().getLong(PENDING) > 0;
    }

    private static void recordNausea(CompoundTag data) {
        data.putBoolean(NAUSEA_RECORDED, true);
        enqueue(data, 1);
    }

    @SubscribeEvent
    public static void effectAdded(MobEffectEvent.Added event) {
        if (event.getEntity() instanceof EntityMaid maid && maid.level() instanceof ServerLevel
                && maid.isAlive() && event.getEffectInstance().getEffect() == MobEffects.CONFUSION
                && event.getOldEffectInstance() == null) {
            // 旧实例为空代表新的一轮，即使移除与重新施加发生在同一刻也能区分。
            recordNausea(maid.getPersistentData());
        }
    }

    @SubscribeEvent
    public static void joined(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof EntityMaid maid)
            observeNausea(maid, maid.getPersistentData());
    }

    private static void observeNausea(EntityMaid maid, CompoundTag data) {
        boolean active = maid.hasEffect(MobEffects.CONFUSION);
        if (active == data.getBoolean(NAUSEA_RECORDED)) return;
        if (active) recordNausea(data);
        else data.remove(NAUSEA_RECORDED);
    }

    static void tick(EntityMaid maid) {
        if (!maid.isAlive() || maid.isRemoved()) return;
        CompoundTag data = maid.getPersistentData();
        // 从存档恢复和强制施加效果可能跳过添加事件，以实际效果补齐状态边沿。
        observeNausea(maid, data);
        long pending = data.getLong(PENDING);
        if (pending <= 0 || SustainedForceSessions.controlled(maid)) return;
        // 持续坐姿等日常动作可能保持一小时；仅沿用已识别的随机级日常动作让位规则。
        String active = MaidAnimationData.activeAction(maid);
        if (!active.isEmpty()) {
            int priority = MaidAnimationData.activePriority(maid);
            if (priority > MaidAnimationData.PRIORITY_RANDOM || !MaidAmbientReactionEvent.ordinaryBody(active, priority)) return;
        }
        if (KneelRetchActions.tryManual(maid, "retch")) {
            if (pending == 1) data.remove(PENDING);
            else data.putLong(PENDING, pending - 1);
        }
    }
}
