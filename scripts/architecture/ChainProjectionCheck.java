package com.github.JumDa5he.moreanimation.collision.client;

import org.joml.Vector3f;

import java.util.Random;

public final class ChainProjectionCheck {
    public static void main(String[] args) {
        var solver = new ChainProjection(12);
        var target = new Vector3f();
        Random random = new Random(230);
        for (int round = 0; round < 6000; round++) {
            int n = 1 + round % 12;
            var root = solver.joints[0].set(.15f, -.23f, -.03f);
            for (int i = 0; i < n; i++) {
                solver.joints[i + 1].set(solver.joints[i]).add(random.nextFloat() * .05f, .09f, -.03f);
            }
            target.set(random.nextFloat() * 2 - 1, random.nextFloat() * 2, random.nextFloat() - .5f);
            if (!solver.solve(n, target, .97f) || !root.equals(.15f, -.23f, -.03f))
                throw new AssertionError("根部漂移");
            for (int i = 0; i < n; i++) {
                float length = solver.joints[i].distance(solver.joints[i + 1]);
                if (!(Math.abs(length - solver.lengths[i]) < .00001f)) throw new AssertionError("骨长不守恒");
            }
        }
        if (solver.solve(2, target.set(Float.NaN), 1)) throw new AssertionError("非法目标");
        System.out.println("抓持与梳毛共用的关节求解通过 6000 组根部及骨长检查");
    }
}
