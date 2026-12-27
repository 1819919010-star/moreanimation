package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.api.event.MaidAttackEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

@EventBusSubscriber(modid = "moreanimation")
public class KowtowEvent {
    private KowtowEvent() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onMaidAttack(MaidAttackEvent event) {
        tryStartKowtow(event.getMaid(), event.getSource());
    }

    @SubscribeEvent
    public static void onFinalizedDamage(LivingDamageEvent.Pre event) {
        if (event.getEntity() instanceof EntityMaid maid) {
            tryStartKowtow(maid, event.getSource());
        }
    }

    private static void tryStartKowtow(EntityMaid maid, DamageSource source) {
        if (maid.level().isClientSide()) return;
        if (!maid.isAlive()) return;
        Entity direct = source.getDirectEntity();
        if (!(direct instanceof Projectile) && !source.is(DamageTypeTags.IS_PROJECTILE)) return;
        // 兼容仅通过伤害标签声明远程攻击的模组，真实弹射物优先核实发射者。
        Entity projectileOwner = direct instanceof Projectile projectile ? projectile.getOwner() : null;
        Player shooter = projectileOwner instanceof Player player ? player
                : projectileOwner == null && source.getEntity() instanceof Player player ? player : null;
        if (shooter == null || maid.getOwnerUUID() == null
                || !maid.getOwnerUUID().equals(shooter.getUUID())) return;

        // 本体和 NeoForge 可能为同一支弹射物各通知一次，已受理的动作本身就是去重依据。
        if (MaidAnimationData.activePriority(maid) >= MaidAnimationData.PRIORITY_INTERACTION) return;
        MaidAnimationData.requestBody(maid, "kowtow", MaidAnimationData.duration("kowtow"),
                MaidAnimationData.PRIORITY_INTERACTION, true);
    }
}
