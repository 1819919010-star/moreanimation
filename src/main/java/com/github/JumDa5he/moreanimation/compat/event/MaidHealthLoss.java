package com.github.JumDa5he.moreanimation.compat.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;

/**
 * 只分发最终实际扣掉的生命值。攻击意图、投射物命中和死亡确认仍各自处理。
 */
public final class MaidHealthLoss {
    private MaidHealthLoss() {
    }

    public static void apply(EntityMaid maid, DamageSource source, float loss) {
        if (maid.level().isClientSide || !maid.isAlive() || maid.isRemoved() || !Float.isFinite(loss) || loss <= 0)
            return;
        if (source.is(DamageTypes.FALL) && loss > 10) BrokenLegEvent.begin(maid);
        MaidInteractionEvent.groundContact(maid, source);
        CryingEvent.onHealthLoss(maid, source, loss);
    }
}
