package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.collision.ForceSessionFrame;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;

/**
 * 在尾部惯性时钟内推进外力。世界方向与模型分开保存，转身或切换镜头不改变受力方向。
 */
final class AppendageSprings {
    static final class Load {
        final HitRegion region;
        final String bone;
        int zone;
        Vec3 local;
        final Vector3f target = new Vector3f(), value = new Vector3f(), previous = new Vector3f(), velocity = new Vector3f();
        final Vector3f[] wave = new Vector3f[CollisionTailDynamics.MAX_LINKS], prior = new Vector3f[wave.length];
        final Vector3f goal = new Vector3f(), oldGoal = new Vector3f(), nextGoal = new Vector3f();
        final float[] tension = new float[wave.length];
        float extension, previousExtension, requested;
        int segments = 1;
        boolean initialized;
        boolean driven;

        Load(HitRegion region, String bone) {
            this.region = region;
            this.bone = bone;
            wave[0] = value;
            prior[0] = previous;
            for (int i = 1; i < wave.length; i++) {
                wave[i] = new Vector3f();
                prior[i] = new Vector3f();
            }
        }

        boolean step() {
            for (int i = 0; i < segments; i++) prior[i].set(wave[i]);
            previousExtension = extension;
            extension += (requested - extension) * (driven ? .48f : .30f);
            oldGoal.set(goal);
            if (driven) goal.lerp(nextGoal, .63f);
            float omega = region.ear() ? 20f : 16f;
            // 每刻两次半隐式积分，松手只撤去目标，保留当前位置与速度。
            for (int i = 0; i < 2; i++) {
                velocity.fma(.025f * omega * omega, target).fma(-.025f * omega * omega, value)
                        .mul(1 / (1 + .025f * 1.03f * omega));
                if (velocity.lengthSquared() > 324) velocity.normalize(18);
                value.fma(.025f, velocity);
                if (value.lengthSquared() > 1) value.normalize();
                // 从命中节向父节传递；长链压缩传播时间，但每节仍读取上一个子步的数据。
                float propagation = Math.min(.89f, .40f + .028f * segments);
                for (int j = segments - 1; j > 0; j--) wave[j].lerp(wave[j - 1], propagation);
            }
            boolean alive = driven || velocity.lengthSquared() + extension * extension > 1e-6f;
            for (int i = 0; i < segments && !alive; i++) alive = wave[i].lengthSquared() > 1e-6f;
            target.zero();
            requested = 0;
            driven = false;
            return alive;
        }
    }

    final ArrayList<Load> loads = new ArrayList<>(2);
    private int stamp;
    private boolean bound;
    long appliedAt = Long.MIN_VALUE;
    float peakAngle;

    boolean active() {
        return !loads.isEmpty();
    }

    private Load get(HitRegion region, String bone, int zone, Vec3 local) {
        Load found = null;
        for (int i = 0; i < loads.size(); i++) {
            Load load = loads.get(i);
            if (load.region == region && load.bone.equals(bone)) {
                found = load;
                break;
            }
        }
        if (found == null) {
            if (loads.size() == 24) loads.remove(0);
            found = new Load(region, bone);
            loads.add(found);
        }
        found.zone = zone;
        found.local = local;
        return found;
    }

    void impulse(CollisionImpactPacket packet) {
        var contact = packet.manual();
        var load = get(contact.region(), contact.bone(), contact.zone(), contact.localPoint());
        var global = packet.inBasis(0);
        float v = global.strength() * (contact.region().ear() ? 52 : 44);
        load.velocity.add(-global.right() * v, contact.up() * v, global.forward() * v);
    }

    void drive(ForceSessionFrame f) {
        var load = get(f.region(), f.bone(), f.boneId(), f.local());
        var force = f.force();
        var grip = f.grip();
        var anchor = f.anchor();
        double k = .72 / Math.max(.08, f.radius());
        var angles = f.dragAngles();
        double steer = (f.region().ear() ? .080 : .055) * (1 - .92 * f.traction().load());
        load.target.set((float) (force.x * 1.52 + k * (grip.x - anchor.x) + angles.x * steer),
                (float) (force.y * 1.52 + k * (grip.y - anchor.y) + angles.y * steer),
                (float) (force.z * 1.52 + k * (grip.z - anchor.z) + angles.z * steer));
        // 抓住不动、轻挪和大幅侧拉应有明显的层次。主动转头带来的位置误差不能单独压满耳部限位。
        float limit = 1;
        if (f.region().ear()) {
            double input = angles.length() + Math.max(0, f.force().length() - .62) * 3;
            double amount = com.github.JumDa5he.moreanimation.collision.SustainedForceMath.smooth(.35, 6.6, input);
            limit = (float) (.41 + .59 * Math.sqrt(amount));
        }
        if (load.target.lengthSquared() > limit * limit) load.target.normalize(limit);
        Vec3 offset = grip.subtract(f.root());
        load.nextGoal.set((float) offset.x, (float) offset.y, (float) offset.z);
        if (!load.initialized) {
            load.initialized = true;
            load.goal.set(load.nextGoal);
            load.oldGoal.set(load.goal);
        }
        load.requested = f.traction().extension();
        load.driven = true;
    }

    void step(EntityMaid maid) {
        if (!active() || maid == null) return;
        int next = ActivePushPullTarget.modelStamp(maid);
        if (bound && stamp != next) {
            loads.clear();
            bound = false;
            return;
        }
        stamp = next;
        bound = true;
        for (int i = loads.size() - 1; i >= 0; i--) {
            var l = loads.get(i);
            var part = BoneHitPicker.part(maid, l.region, l.bone, l.zone);
            if (part != null) l.segments = Math.min(l.wave.length, part.index() + 1);
            if (!l.step()) loads.remove(i);
        }
        if (!active()) bound = false;
    }
}
