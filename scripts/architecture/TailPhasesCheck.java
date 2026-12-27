package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.hand.client.FlickFall;

/** 按服务器真实落脚和换段时间校验边界，不依赖客户端时钟和包到达时刻。 */
public final class TailPhasesCheck {
    private static void phase(String expected, String action, long age, long landing, long phaseStart) {
        long start = 9032198314L;
        String actual = TailStepEvent.nextPhase(action, age, landing < 0 ? -1 : start + landing, start + phaseStart, start + age);
        if (!java.util.Objects.equals(actual, expected)) throw new AssertionError(action + " @" + age + " -> " + actual);
    }

    public static void main(String[] args) {
        phase(null, "tail_step", 29, 13, 0);
        phase("step2", "tail_step", 30, 13, 0);
        phase(null, "step2", 1000, -1, 30);
        phase(null, "step2", 213, 13, 30);
        phase("tail_step_tug", "step2", 214, 13, 30);
        phase(null, "step2", 217, 17, 30);
        phase("tail_step_tug", "step2", 218, 17, 30);
        phase(null, "tail_step_tug", 514, 13, 214);
        phase("tail_step_break", "tail_step_tug", 515, 13, 214);
        phase(null, "tail_step_break", 100000, 13, 515);
        phase(null, "CLEANTAIL", 515, 13, 515);
        if (FlickFall.relativeDrop(-16, -12, 1) != -4 || FlickFall.relativeDrop(0, -12, 1) != 0
                || FlickFall.relativeDrop(-8, -4, 1) != -6 || FlickFall.relativeDrop(-16, 0, 1) != -16)
            throw new AssertionError("坐姿摔倒重复下沉");
        System.out.println("通过踩尾阶段起点、循环、停帧与弹额头坐姿检查");
    }
}
