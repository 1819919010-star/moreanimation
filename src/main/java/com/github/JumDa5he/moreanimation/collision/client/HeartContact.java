package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import com.github.JumDa5he.moreanimation.hand.client.HandPairView;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** 从当前模型的面部几何取中心。上身先前倾，颈部只校正剩余几厘米，最后将实测脸心交给手腕定位。 */
final class HeartContact {
    private final Node head, torso;
    private final Vector3f point, before = new Vector3f(), goal = new Vector3f(), end = new Vector3f();
    private final Vector3f delta = new Vector3f(), offset = new Vector3f();
    private final Matrix4f inverse = new Matrix4f();
    private final ContactPlan.Constraint lean = new ContactPlan.Constraint();
    private final Vector3f position = new Vector3f();
    private HandPairView pair;
    private float weight;
    private boolean shifted;

    HeartContact(ContactBones bones, Node head, Node torso) {
        this.head = head;
        this.torso = torso != head && ContactSpace.under(head, torso) ? torso : null;
        var face = bones.face(head.name);
        boolean nativeAxes = !(head.pose instanceof ContactBones.Location);
        point = new Vector3f(head.pivot);
        if (face != null && Float.isFinite(face.x() + face.y() + face.z())) {
            float sign = nativeAxes ? -1 : 1;
            point.add(sign * face.x() / 16, sign * face.y() / 16, face.z() / 16);
        } else {
            // 部分皮肤没有独立眼骨或可读脸盒，使用头骨局部的默认面心。
            point.add(0, nativeAxes ? -.2f : .2f, -.24f);
        }
    }

    void capture(EntityMaid maid, Vec3 origin, float partial) {
        if (!(maid.getOwner() instanceof Player player)) return;
        var view = HandPairView.get(player);
        if (view == null) return;
        weight = view.contact(player, origin, partial);
        if (weight <= 0) return;
        var target = player.getPosition(partial).subtract(origin)
                .add(HandLinkIk.forward(player.getViewYRot(partial)).scale(.675));
        goal.set((float) target.x, 0, (float) target.z);
        pair = view;
    }

    boolean active() {
        return pair != null;
    }

    void solve(ContactSpace space, ContactSolver solver, long tick) {
        space.invalidate();
        if (!space.update(head)) return;
        head.world.transformPosition(point, before);
        if (!before.isFinite()) return;
        goal.y = before.y - .024f;
        goal.lerp(before, 1 - weight);
        end.set(before);
        if (torso != null && space.update(torso)) {
            torso.pose.rotation(lean.upperBefore);
            lean.upper = torso;
            lean.corrected = true;
            solver.align(lean, torso, lean.upperBefore, head, point, goal, .22f * weight);
            space.update(head);
            head.world.transformPosition(point, end);
        }
        delta.set(goal).sub(end);
        float length = delta.length();
        if (length > .045f * weight) delta.mul(.045f * weight / length);
        if (delta.lengthSquared() > 1.e-9f) {
            inverse.set(head.parent == null ? space.root : head.parent.world).invert().transformDirection(delta);
            head.pose.position(position);
            head.pose.offset(delta, offset);
            offset.add(position);
            if (offset.isFinite()) {
                shifted = true;
                head.pose.move(offset);
                space.invalidate(head);
                space.update(head);
                head.world.transformPosition(point, end);
            }
        }
        if (!end.isFinite() || end.distanceSquared(goal) > before.distanceSquared(goal) + 1.e-6f) {
            undo();
            space.invalidate();
            end.set(before);
        }
        pair.focus(space.entityOrigin.add(end.x, end.y, end.z), weight, tick);
    }

    private void undo() {
        if (shifted) head.pose.move(position);
        shifted = false;
        lean.restore();
    }

    void restore() {
        undo();
        pair = null;
    }
}
