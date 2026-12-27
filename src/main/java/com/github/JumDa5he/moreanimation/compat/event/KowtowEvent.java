package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.api.event.MaidAttackEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "moreanimation")
public class KowtowEvent {
    private KowtowEvent() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onMaidAttack(MaidAttackEvent event) {
        tryStartKowtow(event.getMaid(), event.getSource());
    }

    @SubscribeEvent
    public static void onFinalizedDamage(LivingHurtEvent event) {
        if (event.getEntity() instanceof EntityMaid maid) {
            tryStartKowtow(maid, event.getSource());
        }
    }

    private static void tryStartKowtow(EntityMaid maid, DamageSource source) {
        if (maid.level().isClientSide()) return;
        if (!(source.getDirectEntity() instanceof Projectile projectile)) return;
        if (!maid.isAlive()) return;
        Entity projectileOwner = projectile.getOwner();
        Entity causing = source.getEntity();
        Player shooter = projectileOwner instanceof Player player ? player
                : projectileOwner == null && causing instanceof Player player ? player : null;
        if (shooter == null || maid.getOwnerUUID() == null
                || !maid.getOwnerUUID().equals(shooter.getUUID())) return;

        // 本体和 Forge 可能为同一支弹射物各通知一次，已受理的动作本身就是去重依据。
        if (MaidAnimationData.activePriority(maid) >= MaidAnimationData.PRIORITY_INTERACTION) return;
        MaidAnimationData.requestBody(maid, "kowtow", MaidAnimationData.duration("kowtow"),
                MaidAnimationData.PRIORITY_INTERACTION, true);
    }
}
