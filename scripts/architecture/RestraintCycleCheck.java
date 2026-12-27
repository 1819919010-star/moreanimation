package com.github.JumDa5he.moreanimation.compat.event;

import java.util.UUID;

import static com.github.JumDa5he.moreanimation.compat.event.RestraintCycle.Change.*;

/**
 * 同一段持续哭泣只能收尾一次，换绳和提前解绑均不能留下无限时长。
 */
public final class RestraintCycleCheck {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("拴绳哭泣状态转换异常");
    }

    public static void main(String[] args) {
        var cycle = new RestraintCycle();
        var player = new UUID(1, 2);
        var fence = new UUID(3, 4);
        check(cycle.step(true, player, 0) == NONE);
        check(cycle.step(true, player, 599) == NONE);
        check(cycle.step(true, player, 600) == BEGIN);
        check(cycle.step(true, player, 601) == NONE);
        check(cycle.step(true, fence, 602) == FINISH);
        check(cycle.step(false, null, 603) == NONE);
        check(cycle.step(true, player, 604) == NONE);
        check(cycle.step(true, player, 1204) == BEGIN);
        cycle.comfort(true, player, 1205);
        check(cycle.step(true, player, 2405) == NONE);
        check(cycle.step(true, fence, 2406) == NONE);
        check(cycle.step(true, fence, 3006) == BEGIN);
        check(cycle.step(false, null, 3007) == FINISH);
        check(cycle.step(false, null, 3008) == NONE);
        System.out.println("PASS 拴绳、换持绳者、安抚和解绑");
    }
}
