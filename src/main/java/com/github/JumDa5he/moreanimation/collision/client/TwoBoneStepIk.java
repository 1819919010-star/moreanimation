package com.github.JumDa5he.moreanimation.collision.client;

import org.joml.Vector3f;

/** 在髋关节父空间解两段三角形，足目标限制在腿长可达区间内。 */
final class TwoBoneStepIk {
    private final Vector3f reach = new Vector3f(), bend = new Vector3f();
    final Vector3f knee = new Vector3f(), ankle = new Vector3f();

    boolean solve(Vector3f hip, Vector3f goal, float upper, float lower, Vector3f pole) {
        if (!hip.isFinite() || !goal.isFinite() || !pole.isFinite()
                || !Float.isFinite(upper + lower) || upper < .004f || lower < .004f) return false;
        reach.set(goal).sub(hip);
        float requested = reach.length();
        if (requested < .0001f) return false;
        reach.div(requested);
        float margin = Math.min(upper, lower) * .00005f;
        float distance = Math.max(Math.abs(upper - lower) + margin, Math.min(upper + lower - margin, requested));
        bend.set(pole).fma(-pole.dot(reach), reach);
        if (bend.lengthSquared() < .00001f) {
            if (Math.abs(reach.y) < .8f) bend.set(0, 1, 0);
            else bend.set(1, 0, 0);
            bend.fma(-bend.dot(reach), reach);
        }
        bend.normalize();
        float along = (upper * upper - lower * lower + distance * distance) / (2 * distance);
        float height = (float) Math.sqrt(Math.max(0, upper * upper - along * along));
        knee.set(hip).fma(along, reach).fma(height, bend);
        ankle.set(hip).fma(distance, reach);
        return knee.isFinite() && ankle.isFinite();
    }
}
