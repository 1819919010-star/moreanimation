package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.collision.client.SackYsmMask;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;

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
        OPEN.add(animatable);
        YsmAnimationBridge.before(animatable);
    }

    public static void finish(Object animatable) {
        if (!OPEN.remove(animatable)) return;
        try {
            try {
                YsmStepLeg.restore(animatable);
            } finally {
                YsmStandingHandPose.restore(animatable);
            }
        } finally {
            try {
                YsmAnimationBridge.restoreCollision(animatable);
            } finally {
                try {
                    GroomingYsm.restore(animatable);
                } finally {
                    YsmFaceAnchors.finish(animatable);
                    YsmAnimationBridge.finish(animatable);
                }
            }
        }
    }

    public static void endFrame() {
        if (OPEN.isEmpty()) return;
        SackYsmMask.finish();
        for (Object animatable : OPEN.toArray()) finish(animatable);
    }
}
