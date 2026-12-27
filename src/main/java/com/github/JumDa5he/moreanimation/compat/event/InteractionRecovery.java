package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.ActionPreferences;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.Tag;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * 只恢复本模组确实改变过的字段，兼容旧档中原本就被关闭 AI 的实体。
 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class InteractionRecovery {
    private static final String HOLDER = "moreanimation_anchor_session";
    private static final String NO_AI = "moreanimation_anchor_original_no_ai";

    private InteractionRecovery() {
    }

    static void save(EntityMaid maid, UUID token) {
        var data = maid.getPersistentData();
        data.putUUID(HOLDER, token);
        data.putBoolean(NO_AI, maid.isNoAi());
    }

    static void restore(EntityMaid maid, UUID token) {
        var data = maid.getPersistentData();
        if (!data.hasUUID(HOLDER) || !token.equals(data.getUUID(HOLDER))) return;
        if (data.contains(NO_AI, Tag.TAG_BYTE)) maid.setNoAi(data.getBoolean(NO_AI));
        data.remove(HOLDER);
        data.remove(NO_AI);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLoad(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof EntityMaid maid)) return;
        ActionPreferences.initialize(maid);
        var data = maid.getPersistentData();
        if (InteractionAnimationGuard.session(maid) != null) return;
        if (data.hasUUID(HOLDER)) restore(maid, data.getUUID(HOLDER));
        data.remove("moreanimation_death_delay");
        data.remove("moreanimation_death_animation_elapsed");
        data.remove(MaidAnimationData.FACE_INTERACTION_ACTIVE);
        data.remove(MaidAnimationData.TAIL_INTERACTION_ACTIVE);
        MaidAnimationData.clearOrphanedInteraction(maid);
    }
}
