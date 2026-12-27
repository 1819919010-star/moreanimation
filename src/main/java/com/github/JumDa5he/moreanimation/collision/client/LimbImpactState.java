package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.collision.CollisionSpring;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.LocalImpactProfile;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * 每个受力区域独立衰减。方向保存在世界坐标中，角色转身时不会带着外力一起旋转。
 */
final class LimbImpactState {
    private static final int SIZE = HitRegion.values().length;
    private final Motion[] motions = new Motion[SIZE];
    private int activeCount;
    private HitRegion latest;
    SustainedForcePose hold;
    private Debug drawn;
    private long drawnTick;

    record Debug(HitRegion region, Vec3 target, boolean solved, boolean constrained, String channels) {
    }

    private static final class Motion {
        final CollisionSpring.Timeline x, y, z, twist;
        final LocalImpactProfile.Chain chain;

        Motion(long tick, LocalImpactProfile.Chain chain) {
            this.chain = chain;
            x = translation(tick);
            y = translation(tick);
            z = translation(tick);
            double angle = Math.toRadians(chain.angle());
            twist = new CollisionSpring.Timeline(tick, angle, 2 * Math.PI * chain.hz(), chain.damping(),
                    -angle, angle, Math.toRadians(chain.speed()));
        }

        private CollisionSpring.Timeline translation(long tick) {
            return new CollisionSpring.Timeline(tick, chain.reach(), 2 * Math.PI * chain.hz(), chain.damping());
        }

        boolean step(long tick) {
            x.sampleThrough(tick);
            y.sampleThrough(tick);
            z.sampleThrough(tick);
            twist.sampleThrough(tick);
            return x.resting() && y.resting() && z.resting() && twist.resting();
        }
    }

    void impact(CollisionImpactPacket packet) {
        var hit = packet.manual();
        var region = hit.region();
        int i = region.ordinal();
        var m = motions[i];
        if (m == null) {
            m = new Motion(packet.tick(), LocalImpactProfile.of(region).chain());
            motions[i] = m;
            activeCount++;
        }
        latest = region;
        drawn = null;
        var world = packet.inBasis(0);
        double x = -world.right(), y = hit.up(), z = world.forward();
        Vec3 moment = new Vec3(-world.torqueRight(), world.torqueUp(), world.torqueForward());
        Vec3 lever = hit.point().subtract(hit.pivot());
        double length = lever.length();
        // 力矩沿接触切向产生少量位移；支点附近连续减弱，避免短力臂被归一化放大。
        Vec3 tangent = moment.cross(lever).scale(1 / Math.max(.16, length));
        double end = packet.strength() * (m.chain.primary() + m.chain.parent()) * 1.48;
        double adjacent = m.chain.adjacent();
        long now = packet.tick();
        m.x.impulseAt(now, x * end + adjacent * tangent.x);
        m.y.impulseAt(now, y * end + adjacent * tangent.y);
        m.z.impulseAt(now, z * end + adjacent * tangent.z);
        // 轴向偏心分量驱动末节的小幅扭转；其余方向由腕或足的三维目标决定。
        var local = packet.inBasis(packet.basisYaw());
        double torsion = local.torqueUp() + .35 * local.torqueRight() + .20 * local.torqueForward();
        m.twist.impulseAt(now, torsion * adjacent * 8);
    }

    void sustain(SustainedForcePose current) {
        hold = current;
        latest = current.region();
    }

    void advance(long tick) {
        for (int i = 0; i < motions.length; i++) {
            Motion m = motions[i];
            if (m != null && m.step(tick)) {
                motions[i] = null;
                activeCount--;
            }
        }
    }

    boolean resting() {
        return activeCount == 0 && hold == null;
    }

    boolean active(HitRegion region) {
        return motions[region.ordinal()] != null || hold != null && hold.region() == region;
    }

    /**
     * 返回弧度；输出向量为实际链长的比例，同一逻辑刻的多个绘制通道共用。
     */
    float amplitude(HitRegion region, float partial, Vector3f worldOffset) {
        Motion m = motions[region.ordinal()];
        if (m == null) {
            worldOffset.zero();
            return 0;
        }
        float t = Math.max(0, Math.min(1, partial));
        worldOffset.set(sample(m.x, t), sample(m.y, t), sample(m.z, t));
        float length = worldOffset.length();
        if (length > m.chain.reach()) worldOffset.mul((float) m.chain.reach() / length);
        return sample(m.twist, t);
    }

    private static float sample(CollisionSpring.Timeline axis, float t) {
        return (float) (axis.previous() + (axis.current() - axis.previous()) * t);
    }

    static void record(EntityMaid maid, HitRegion region, Vec3 targetWorld, boolean solved, boolean constrained, String channels) {
        if (!BoneHitDebug.enabled()) return;
        var state = CollisionForceState.active(maid);
        if (state != null && state.hold != null && state.hold.region() == region)
            SustainedForcePose.owner(maid, channels + (constrained ? " / 原约束占用" : solved ? " / 已求解" : " / 等待可达端点"));
        if (state == null || state.limbs == null || state.limbs.latest != region) return;
        var self = state.limbs;
        self.drawn = new Debug(region, targetWorld, solved, constrained, channels);
        self.drawnTick = maid.level().getGameTime();
    }

    static Debug debug(EntityMaid maid) {
        var state = CollisionForceState.active(maid);
        if (state == null || state.limbs == null) return null;
        var self = state.limbs;
        return maid.level().getGameTime() - self.drawnTick <= 1 ? self.drawn : null;
    }
}
