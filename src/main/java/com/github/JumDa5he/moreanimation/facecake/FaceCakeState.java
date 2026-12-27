package com.github.JumDa5he.moreanimation.facecake;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.CakeBlock;

/** 仅保存蛋糕本身；剩余时间按已加载的服务端逻辑刻推进。 */
public record FaceCakeState(int phase, int waitTicksRemaining, int biteStage,
                            int biteTicksRemaining, long generation) {
    public static final String NBT_KEY = "moreanimation_face_cake";
    public static final int VERSION = 1;
    public static final int NONE = 0, ATTACHED_WAITING = 1, EATING = 2;
    public static final int WAIT_TICKS = 600, BITE_TICKS = 20;
    public static final int MAX_BITE_STAGE = CakeBlock.MAX_BITES;

    public boolean attached() { return phase != NONE; }

    public static FaceCakeState read(CompoundTag persistent) {
        if (!persistent.contains(NBT_KEY, Tag.TAG_COMPOUND)) return empty(0);
        CompoundTag tag = persistent.getCompound(NBT_KEY);
        long generation = Math.max(0, tag.getLong("generation"));
        int phase = tag.getInt("phase"), stage = tag.getInt("biteStage");
        if (tag.getInt("version") != VERSION || generation == Long.MAX_VALUE || phase < NONE || phase > EATING
                || stage < 0 || stage > MAX_BITE_STAGE) return empty(generation);
        if (phase == NONE) return empty(generation);
        return new FaceCakeState(phase, phase == EATING ? 0 : Math.max(0, Math.min(WAIT_TICKS, tag.getInt("waitTicksRemaining"))),
                stage, Math.max(1, Math.min(BITE_TICKS, tag.getInt("biteTicksRemaining"))), generation);
    }

    public void write(CompoundTag persistent) {
        CompoundTag tag = persistent.getCompound(NBT_KEY);
        tag.putInt("version", VERSION);
        tag.putInt("phase", phase);
        tag.putLong("generation", generation);
        if (attached()) {
            tag.putInt("waitTicksRemaining", waitTicksRemaining);
            tag.putInt("biteStage", biteStage);
            tag.putInt("biteTicksRemaining", biteTicksRemaining);
        } else {
            tag.remove("waitTicksRemaining");
            tag.remove("biteStage");
            tag.remove("biteTicksRemaining");
        }
        persistent.put(NBT_KEY, tag);
    }

    public FaceCakeState attach() {
        // 留最后一个序号给清除通知；异常存档也不能令序号溢出并恢复陈旧蛋糕。
        if (generation >= Long.MAX_VALUE - 1) return empty(Long.MAX_VALUE);
        return new FaceCakeState(ATTACHED_WAITING, WAIT_TICKS, 0, BITE_TICKS, nextGeneration());
    }

    public FaceCakeState clear() { return empty(nextGeneration()); }

    /** 一次调用只前进一步，不根据卸载期间经过的世界时间补吃。 */
    public FaceCakeState tick() {
        if (attached() && generation >= Long.MAX_VALUE - 1) return clear();
        if (phase == ATTACHED_WAITING) {
            int wait = Math.max(0, waitTicksRemaining - 1);
            return new FaceCakeState(wait == 0 ? EATING : ATTACHED_WAITING, wait, biteStage,
                    BITE_TICKS, wait == 0 ? nextGeneration() : generation);
        }
        if (phase == EATING) {
            if (biteTicksRemaining > 1)
                return new FaceCakeState(EATING, 0, biteStage, biteTicksRemaining - 1, generation);
            // 原版蛋糕可见阶段为零至六，第七口才移除。
            return biteStage == MAX_BITE_STAGE ? clear()
                    : new FaceCakeState(EATING, 0, biteStage + 1, BITE_TICKS, nextGeneration());
        }
        return this;
    }

    private long nextGeneration() { return generation == Long.MAX_VALUE ? Long.MAX_VALUE : generation + 1; }
    private static FaceCakeState empty(long generation) { return new FaceCakeState(NONE, 0, 0, 0, generation); }
}
