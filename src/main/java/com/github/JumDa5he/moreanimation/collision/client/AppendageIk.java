package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 世界牵引、近景拖尾和梳毛复用同一段长及父空间求解。各入口只决定柔度和恢复范围。
 */
final class AppendageIk {
    interface Writer {
        float amplitude(int index, int count, float requested);

        void remember(Node node);
    }

    private final ChainProjection projection = new ChainProjection(CollisionTailDynamics.MAX_LINKS);
    private final Vector3f segment = new Vector3f(), desired = new Vector3f(), origin = new Vector3f();
    private final Vector3f base = new Vector3f(), angles = new Vector3f();
    private final Quaternionf correction = new Quaternionf(), local = new Quaternionf(), step = new Quaternionf();
    private final Matrix4f inverse = new Matrix4f();

    float solve(PoseContactRig rig, Node[] chain, int count, Vector3f point,
                Vector3f goal, float reach, Writer writer) {
        if (count < 1 || count > chain.length || count > projection.lengths.length || !rig.beginAppendages()) return 0;
        var joints = projection.joints;
        for (int i = 0; i < count; i++) {
            Node node = chain[i];
            if (node == null || !rig.sampleAppendage(node)) return 0;
            node.world.transformPosition(node.pivot, joints[i]);
        }
        Node hit = chain[count - 1];
        hit.world.transformPosition(point, joints[count]);
        if (!projection.solve(count, goal, reach)) return 0;
        float peak = 0;
        for (int i = 0; i < count; i++) {
            Node node = chain[i];
            Node child = i + 1 < count ? chain[i + 1] : hit;
            if (projection.lengths[i] < .001f || !rig.sampleAppendage(child) || !rig.sampleAppendage(node)) continue;
            child.world.transformPosition(i + 1 < count ? child.pivot : point, segment);
            node.world.transformPosition(node.pivot, origin);
            inverse.set(node.world).invert();
            inverse.transformDirection(segment.sub(origin));
            inverse.transformDirection(desired.set(joints[i + 1]).sub(joints[i]));
            if (!segment.isFinite() || !desired.isFinite() || Math.min(segment.lengthSquared(), desired.lengthSquared()) < 1.e-9f)
                continue;
            correction.rotationTo(segment.normalize(), desired.normalize());
            float angle = 2 * (float) Math.acos(Math.min(1, Math.abs(correction.w)));
            if (angle < .0001f) continue;
            float actual = Math.min(angle, writer.amplitude(i, count, angle));
            if (!Float.isFinite(actual) || actual <= 0) continue;
            node.pose.rotation(base);
            local.rotationZYX(base.z, base.y, base.x).mul(step.identity().slerp(correction, actual / angle)).normalize();
            CollisionTailRig.eulerNear(local, base, angles);
            if (!angles.isFinite()) continue;
            writer.remember(node);
            node.pose.rotate(angles);
            rig.appendageChanged(node);
            peak = Math.max(peak, actual);
        }
        return peak;
    }
}
