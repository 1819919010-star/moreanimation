package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.collision.client.SackYsmMask;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.JumDa5he.moreanimation.sleepblanket.YsmBlanketVertexSampler;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * 写入必须在本次绘制结束时撤回。异常中断时由帧末补收，不把修改带给下一个实体。
 */
public final class YsmRenderPass {
    private static final Set<Object> OPEN = Collections.newSetFromMap(new IdentityHashMap<>());

    private YsmRenderPass() {
    }

    public static void begin(Object animatable) {
        finish(animatable);
        YsmLeanGaze.restore(animatable);
        OPEN.add(animatable);
        YsmAnimationBridge.before(animatable);
    }

    public static void finish(Object animatable) {
        if (!OPEN.remove(animatable)) return;
        try {
            try {
                YsmLeanGaze.restore(animatable);
                YsmBlanketVertexSampler.discard(animatable);
                SackYsmMask.finish();
            } finally {
                restorePlayer(animatable);
            }
        } finally {
            try {
                YsmAnimationBridge.restoreCollision(animatable);
            } finally {
                try {
                    GroomingYsm.restore(animatable);
                } finally {
                    YsmAnimationBridge.finish(animatable);
                }
            }
        }
    }

    private static void restorePlayer(Object animatable) {
        try {
            YsmStepLeg.restore(animatable);
        } finally {
            YsmStandingHandPose.restore(animatable);
        }
    }

    public static void endFrame() {
        YsmLeanGaze.endFrame();
        if (OPEN.isEmpty()) return;
        for (Object animatable : OPEN.toArray()) finish(animatable);
    }
}
