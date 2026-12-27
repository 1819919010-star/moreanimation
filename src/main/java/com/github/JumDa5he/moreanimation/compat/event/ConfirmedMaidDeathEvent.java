package com.github.JumDa5he.moreanimation.compat.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraftforge.eventbus.api.Event;

/**
 * 仅在服务端实体首次进入已死亡状态时分发，饰品救援和可取消的伤害流程已结束。
 */
public final class ConfirmedMaidDeathEvent extends Event {
    private final EntityMaid maid;
    private final DamageSource source;

    public ConfirmedMaidDeathEvent(EntityMaid maid, DamageSource source) {
        this.maid = maid;
        this.source = source;
    }

    public EntityMaid maid() {
        return maid;
    }

    public DamageSource source() {
        return source;
    }
}
