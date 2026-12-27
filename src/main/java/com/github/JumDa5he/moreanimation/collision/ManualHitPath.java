package com.github.JumDa5he.moreanimation.collision;

import net.minecraft.world.phys.Vec3;

/** 保存近处实体连续八刻的真实平移，以便核对客户端插值后的骨骼命中。 */
final class ManualHitPath {
    private static final int HISTORY = 8;
    private static final double MAX_STEP = .55, MAX_TRAVEL = 1.35;
    private final Vec3[] points = new Vec3[HISTORY];
    private int latest, count, model;
    private long tick, seat;

    void record(long now, Vec3 pos, long currentSeat, int stamp) {
        if (count != 0 && (now != tick + 1 || currentSeat != seat || stamp != model
                || pos.distanceToSqr(points[latest]) > MAX_STEP * MAX_STEP)) count = 0;
        latest = (latest + 1) % HISTORY;
        points[latest] = pos;
        count = Math.min(count + 1, HISTORY);
        tick = now;
        seat = currentSeat;
        model = stamp;
    }

    Vec3 nearest(Vec3 hint, Vec3 current, long now, long snapshot, long currentSeat, int stamp) {
        if (count == 0 || tick < now - 1 || tick > now || seat != currentSeat || model != stamp) return current;
        Vec3 best = current, newer = current;
        double error = current.distanceToSqr(hint), travel = 0;
        for (int n = 0; n < count && tick - n >= snapshot - HISTORY; n++) {
            Vec3 older = points[(latest - n + HISTORY) % HISTORY];
            Vec3 step = older.subtract(newer);
            double length = step.length();
            if (length > MAX_STEP || travel >= MAX_TRAVEL) break;
            if (length > 1e-7) {
                double portion = Math.min(1, (MAX_TRAVEL - travel) / length);
                double fraction = Math.max(0, Math.min(portion, hint.subtract(newer).dot(step) / (length * length)));
                Vec3 candidate = newer.add(step.scale(fraction));
                double candidateError = candidate.distanceToSqr(hint);
                if (candidateError < error) {
                    best = candidate;
                    error = candidateError;
                }
            }
            travel += length;
            newer = older;
        }
        return best;
    }
}
