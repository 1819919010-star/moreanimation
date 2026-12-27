package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.JumDa5he.moreanimation.groom.GroomingGeometry;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * 只对当前有输入或仍在回弹的链求解。在自然摆动后叠加有限转角，绘制完按相反顺序恢复。
 */
final class AppendageConstraint implements AppendageIk.Writer {
    private static final class Edit {
        Node node;
        final Vector3f before = new Vector3f(), delta = new Vector3f();
        final Vector3f base = new Vector3f(), position = new Vector3f();
        boolean moved;
        float limit;
    }

    private final ArrayList<Edit> edits = new ArrayList<>();
    private int used;
    private final Vector3f point = new Vector3f(), force = new Vector3f(), lever = new Vector3f(), angles = new Vector3f();
    private final Quaternionf local = new Quaternionf();
    private final Vector3f base = new Vector3f(), oldPoint = new Vector3f(), newPoint = new Vector3f();
    private final Matrix4f inverse = new Matrix4f();
    private final Node[] chain = new Node[CollisionTailDynamics.MAX_LINKS];
    private final AppendageIk ik = new AppendageIk();
    private final Vector3f target = new Vector3f();
    private AppendageSprings.Load current;
    private float response;

    @Override
    public float amplitude(int index, int count, float angle) {
        float delay = (float) Math.min(1, current.wave[count - 1 - index].length() * 1.4 + .25);
        return Math.min(angle, index == 0 ? 1.96f : 1.70f) * response * delay;
    }

    @Override
    public void remember(Node node) {
        edit(node, 1.96f);
    }

    void apply(EntityMaid maid, PoseContactRig rig, AppendageSprings springs, float partial) {
        if (!rig.beginAppendages()) return;
        float weight = maid.isSleeping() ? .32f : 1f;
        for (int i = 0; i < springs.loads.size(); i++) {
            var load = springs.loads.get(i);
            AppendagePart part = BoneHitPicker.part(maid, load.region, load.bone, load.zone);
            if (part == null) continue;
            resolve(maid, rig, part, load, Math.max(0, Math.min(1, partial)), weight);
        }
        springs.peakAngle = 0;
        for (int i = 0; i < used; i++) {
            Edit edit = edits.get(i);
            float angle = edit.delta.length();
            if (!Float.isFinite(angle) || angle < .00001f) continue;
            edit.delta.div(angle);
            angle = Math.min(angle, edit.limit);
            var b = edit.before;
            local.rotationZYX(b.z, b.y, b.x);
            boolean shift = edit.base.lengthSquared() > 1e-8f && edit.node.parent != null;
            if (shift) {
                edit.node.world.transformDirection(edit.base, oldPoint);
                inverse.set(edit.node.parent.world).invert().transformDirection(oldPoint);
                local.transformInverse(oldPoint, newPoint);
            }
            local.rotateAxis(angle, edit.delta.x, edit.delta.y, edit.delta.z);
            CollisionTailRig.eulerNear(local, b, angles);
            if (!angles.isFinite()) continue;
            edit.node.pose.rotate(angles);
            if (shift) {
                // 绕耳根转动的平移补偿只改变耳骨，不能把头、颈或实体位置一起拉走。
                local.transform(newPoint);
                oldPoint.sub(newPoint);
                if (oldPoint.isFinite() && oldPoint.lengthSquared() <= .025f) {
                    edit.node.pose.position(edit.position);
                    edit.node.pose.offset(oldPoint, newPoint);
                    edit.moved = true;
                    edit.node.pose.move(newPoint.add(edit.position));
                }
            }
            springs.appliedAt = maid.level().getGameTime();
            springs.peakAngle = Math.max(springs.peakAngle, angle);
        }
        for (int i = 0; i < springs.loads.size(); i++) {
            var load = springs.loads.get(i);
            float extent = load.previousExtension + (load.extension - load.previousExtension) * partial;
            if (extent < .002f || load.region.ear() || maid.isSleeping()) continue;
            var part = BoneHitPicker.part(maid, load.region, load.bone, load.zone);
            if (part != null) pullChain(maid, rig, springs, load, part, partial, extent);
        }
    }

    private void resolve(EntityMaid maid, PoseContactRig rig, AppendagePart part, AppendageSprings.Load load,
                         float partial, float weight) {
        var bones = rig.boundBones();
        Node hit = bones.nodes.get(load.bone);
        if (hit == null || !rig.sampleAppendage(hit)) return;
        var group = bones.tails.bindings().get(hit.name);
        int reserved = -1, touching = -1;
        if (group != null) {
            if (CollisionTailRig.held(maid, group.tailId())) return;
            reserved = GroomingGeometry.brushedSegment(maid.getUUID(), group.tailId());
            touching = rig.selfSegment(group.tailId());
            if (group.segment() <= reserved) return;
        }
        // 材质点与骨枢轴都按当前姿态换算。父节所用力臂直达实际抓点。
        hit.world.transformPosition(point.set((float) load.local.x, (float) load.local.y, (float) load.local.z).add(hit.pivot));
        if (!point.isFinite()) return;
        boolean ear = load.region.ear();
        base.zero();
        if (ear && part.count() == 1 && (ProtectedExpressionBones.channels(maid, hit.name) & ProtectedExpressionBones.POSITION) == 0)
            BoneHitPicker.earBase(maid, load.region, load.bone, base);
        float limit = ear ? 1.04f : part.count() == 1 ? 1.16f : .83f;
        float extent = load.previousExtension + (load.extension - load.previousExtension) * partial;
        float amplitude = limit * (load.zone == 0 ? .61f : load.zone == 1 ? .83f : 1f) * weight * (1 - (ear ? .23f : .84f) * extent);
        Arrays.fill(load.tension, 0);
        for (int i = 0; i <= part.index(); i++) {
            Node node = bones.nodes.get(part.bones()[i]);
            if (node == null || !rig.sampleAppendage(node)
                    || (ProtectedExpressionBones.channels(maid, node.name) & ProtectedExpressionBones.ROTATION) != 0)
                continue;
            var alias = bones.tails.bindings().get(node.name);
            if (alias != null && alias.segment() <= reserved) continue;
            int distance = part.index() - i;
            float share = distance == 0 ? 1f : (float) (.52 * Math.pow(.69, distance - 1));
            if (alias != null && alias.segment() == touching) share *= .4f;
            force.set(load.prior[distance]).lerp(load.wave[distance], partial);
            float strength = force.length();
            load.tension[i] = strength * (share + (1 - share) * extent);
            if (strength < .0001f) continue;
            inverse.set(node.world).invert();
            inverse.transformPosition(point, lever).sub(node.pivot).sub(base);
            inverse.transformDirection(force);
            if (!lever.isFinite() || !force.isFinite() || force.lengthSquared() < 1e-10f) continue;
            if (lever.lengthSquared() < 1e-7f) continue;
            lever.normalize().cross(force.normalize());
            float sine = lever.length();
            if (sine < 1e-5f) continue;
            lever.div((float) Math.sqrt(sine));
            Edit edit = edit(node, limit);
            edit.base.set(base);
            edit.delta.fma(amplitude * share * strength, lever);
        }
    }

    /**
     * 在已经叠加自然尾摆的基姿上做定长的前后迭代，只求尾根至实际材质点这一段。
     */
    private void pullChain(EntityMaid maid, PoseContactRig rig, AppendageSprings springs, AppendageSprings.Load load,
                           AppendagePart part, float partial, float extent) {
        int count = part.index() + 1;
        if (count > chain.length) return;
        var bones = rig.boundBones();
        var binding = bones.tails.bindings().get(load.bone);
        if (binding != null && (CollisionTailRig.held(maid, binding.tailId()) || rig.selfSegment(binding.tailId()) >= 0
                || GroomingGeometry.brushedSegment(maid.getUUID(), binding.tailId()) >= 0)) return;
        for (int i = 0; i < count; i++) {
            Node n = chain[i] = bones.nodes.get(part.bones()[i]);
            if (n == null || (ProtectedExpressionBones.channels(maid, n.name) & ProtectedExpressionBones.ROTATION) != 0)
                return;
        }
        point.set((float) load.local.x, (float) load.local.y, (float) load.local.z).add(chain[count - 1].pivot);
        target.set(load.oldGoal).lerp(load.goal, partial);
        response = extent;
        current = load;
        try {
            float peak = ik.solve(rig, chain, count, point, target, .92f + .046f * extent, this);
            if (peak > 0) {
                springs.appliedAt = maid.level().getGameTime();
                springs.peakAngle = Math.max(springs.peakAngle, peak);
            }
        } finally {
            current = null;
        }
    }

    private Edit edit(Node node, float limit) {
        for (int i = 0; i < used; i++) if (edits.get(i).node == node) return edits.get(i);
        if (used == edits.size()) edits.add(new Edit());
        Edit edit = edits.get(used++);
        edit.node = node;
        edit.delta.zero();
        edit.limit = limit;
        edit.moved = false;
        node.pose.rotation(edit.before);
        return edit;
    }

    void restore() {
        while (used > 0) {
            Edit edit = edits.get(--used);
            if (edit.moved) edit.node.pose.move(edit.position);
            edit.node.pose.rotate(edit.before);
            edit.node = null;
        }
    }
}
