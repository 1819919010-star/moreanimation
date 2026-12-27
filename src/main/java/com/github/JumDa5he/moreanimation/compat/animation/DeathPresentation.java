package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

/**
 * 死亡等待只属于当前实体实例，不把计时写进会被复活或打包的存档。
 */
public interface DeathPresentation {
    void moreanimation$delayRemoval(int ticks);

    static void begin(EntityMaid maid, int duration) {
        if (maid instanceof DeathPresentation animation) {
            animation.moreanimation$delayRemoval(duration);
            maid.deathTime = 0;
        }
    }
}
