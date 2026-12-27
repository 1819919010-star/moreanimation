package com.github.JumDa5he.moreanimation.sleepblanket;

import net.minecraft.world.phys.Vec3;

/** 每次整理只选一次抓点，避免呼吸和摆尾使手掌从一列跳到另一列。 */
public final class BlanketReach {
    public record Arm(Vec3 shoulder, Vec3 palm, double length, boolean rigid) {}
    private record Choice(double x, double error, double cost) {}

    private static final BlanketTuck[] STAGES = java.util.stream.IntStream.rangeClosed(19, 49)
            .filter(age -> age % 3 == 1 || age == 30).mapToObj(BlanketTuck::at).toArray(BlanketTuck[]::new);
    private static final double[] SCALES = {1, .89, .80, .73, .66, .59, .52, .45, .38, .30, .23, .16, .10, .05};
    private boolean ready;
    private double left = -.205, right = .205, size = 1;
    private Arm leftArm, rightArm;

    public boolean ready() {
        return ready;
    }

    double length(boolean first) {
        var arm = first ? leftArm : rightArm;
        return arm == null || arm.rigid ? 0 : arm.length;
    }

    public double grip(boolean first) {
        return first ? left : right;
    }

    BlanketTuck fit(BlanketTuck raw, BlanketSurface.Mesh base) {
        if (!ready || raw == BlanketTuck.REST) return raw;
        double offset = raw.offset() * size;
        double lift = raw.lift() * (.65 + .35 * size);
        if (lift > 0 && !raw.inside()) {
            lift = Math.min(lift, clearance(base, leftArm, left, offset));
            lift = Math.min(lift, clearance(base, rightArm, right, offset));
        }
        return new BlanketTuck(raw.reach(), raw.pinch(), offset, lift, left, right, raw.free(), raw.drop(),
                raw.progress(), raw.first(), raw.inside());
    }

    /** 尾巴把被面顶高后，只使用这只手剩余的竖直行程，不能隔空提布。 */
    private static double clearance(BlanketSurface.Mesh base, Arm arm, double x, double offset) {
        if (arm == null || arm.rigid || !Double.isFinite(x)) return 1;
        int col = (int) Math.round((x - base.xMin()) / base.step());
        if (col < 0 || col > base.columns()) return 1;
        return available(arm, BlanketDrape.predict(base, col, offset));
    }

    private static double available(Arm arm, Vec3 point) {
        double dx = point.x - arm.shoulder.x, dz = point.z - arm.shoulder.z, length = arm.length * .98;
        double ceiling = arm.shoulder.y + Math.sqrt(Math.max(0, length * length - dx * dx - dz * dz));
        return Math.max(0, ceiling - point.y);
    }

    public void select(BlanketSurface.Mesh base, Arm a, Arm b) {
        if (ready || a == null && b == null) return;
        // 侧卧时只用上方的手，床面压住的手继续按睡姿关键帧播放。
        if (a != null && b != null && Math.abs(a.shoulder.y - b.shoulder.y) > .14) {
            if (a.shoulder.y > b.shoulder.y) b = null;
            else a = null;
        }
        leftArm = a;
        rightArm = b;
        double side = a != null && b != null ? Math.copySign(1, a.shoulder.x - b.shoulder.x) : 0;
        double best = Double.POSITIVE_INFINITY;
        boolean shortReach = (a != null && !a.rigid && a.length < .36)
                || (b != null && !b.rigid && b.length < .36);
        for (double scale : SCALES) {
            // 迷你体型保留肩点和骨长，必要时把提拉行程缩到手能够到的范围。
            if (scale < .23 && !shortReach) break;
            var first = search(base, a, side, scale);
            var second = search(base, b, -side, scale);
            double cost = (1 - scale) * .27;
            if (first != null) cost += first.cost;
            if (second != null) cost += second.cost;
            if (cost >= best || first == null && second == null) continue;
            best = cost;
            size = scale;
            left = first == null ? Double.NaN : first.x;
            right = second == null ? Double.NaN : second.x;
            if (first != null && second != null) {
                if (first.error > .045 && first.error > second.error + .025) left = Double.NaN;
                if (second.error > .045 && second.error > first.error + .025) right = Double.NaN;
            }
        }
        ready = true;
    }

    private static Choice search(BlanketSurface.Mesh base, Arm arm, double side, double scale) {
        if (arm == null || arm.length < .05) return null;
        double prefer = side == 0 ? Math.copySign(1, arm.palm.x - arm.shoulder.x) : side;
        if (arm.rigid) {
            double dz = base.opening().neckEdge() + .74 * scale - arm.shoulder.z;
            double error = Math.max(0, dz - arm.length * .87);
            return new Choice(prefer * .43, error, error * 4);
        }
        double natural = prefer * Math.min(.36, Math.max(.18, prefer * arm.shoulder.x + .105));
        Choice best = null;
        for (int col = 0; col <= base.columns(); col++) {
            double x = base.points()[col].x;
            if (Math.abs(x) > .61 || Math.abs(x) < .08 || side * x < 0) continue;
            double error = 0, sum = 0, blocked = 0;
            for (var stage : STAGES) {
                var point = BlanketDrape.predict(base, col, stage.offset() * scale);
                double wanted = stage.lift() * (.65 + .35 * scale);
                double lift = Math.min(available(arm, point), wanted);
                blocked += wanted - lift;
                double distance = arm.shoulder.distanceTo(point.add(0, lift, 0));
                error = Math.max(error, Math.max(distance - arm.length * .985, arm.length * .36 - distance));
                sum += Math.abs(distance - .76 * arm.length);
            }
            double cost = 3.5 * error + sum * .009 + blocked * .06 + Math.abs(x - natural) * .07;
            if (best == null || cost < best.cost) best = new Choice(x, error, cost);
        }
        return best;
    }
}
