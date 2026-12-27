package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.ForceSessionFrame;
import com.github.JumDa5he.moreanimation.collision.GripViewConfig;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import static com.github.JumDa5he.moreanimation.collision.SustainedForceMath.*;

/**
 * 与碰撞弹簧共用逻辑刻。承重角跟随支点，游离肢体跟随有效重力，末梢再滞后一层。
 */
final class SuspensionMotion {
    private static final class Swing {
        Vec3 prior = Vec3.ZERO, value = Vec3.ZERO, velocity = Vec3.ZERO;

        void step(Vec3 target, double stiffness, double damping, double max) {
            prior = value;
            velocity = velocity.scale(damping).add(target.subtract(value).scale(stiffness));
            value = limit(value.add(velocity), max);
        }

        Vec3 sample(float partial) {
            return prior.lerp(value, partial);
        }
    }

    private final Swing trunk = new Swing(), limbs = new Swing(), tips = new Swing(), pendulum = new Swing();
    private float turn, previousTurn, turnSpeed;
    private Vec3 previousVelocity = Vec3.ZERO;
    private Vec3 lastFacing, supportLead = Vec3.ZERO;
    private Vec3 lastPosition;
    private float air, priorAir, weight, priorWeight, compression, priorCompression, landingSpeed;
    private double fallSpeed;
    private boolean flying, landed;
    private Vec3 releaseSpeed = Vec3.ZERO;
    private float releaseBlend;
    private final HitRegion region;
    final GripStruggle struggle;
    final int side;
    private float sideBias;
    float right, forward, hipRoll, hipPitch, arch;
    private float lastRight, lastForward, lastRoll, lastPitch, lastArch;

    SuspensionMotion(ForceSessionFrame frame) {
        region = frame.region();
        struggle = new GripStruggle(region, frame.sessionId().hashCode());
        side = region.arm() || region.leg() || region.ear() ? (region.left() ? -1 : 1) : 0;
    }

    void release(ForceSessionFrame f) {
        if (!f.traction().thrown() || !flying) return;
        // 位置插值会晚几帧才看到出手速度。先使用服务端已施加的速度，再接回实际位移。
        releaseSpeed = limit(f.rootVelocity(), 1.45);
        releaseBlend = 1;
    }

    void step(EntityMaid maid, ForceSessionFrame f, float bodyYaw, boolean driven) {
        var t = f.traction();
        var position = maid.position();
        Vec3 actual = lastPosition == null ? Vec3.ZERO : limit(position.subtract(lastPosition), .7);
        lastPosition = position;
        priorAir = air;
        priorWeight = weight;
        priorCompression = compression;
        lastRight = right;
        lastForward = forward;
        lastRoll = hipRoll;
        lastPitch = hipPitch;
        lastArch = arch;
        if (driven && t.carrying() && !f.grounded()) {
            flying = true;
            landed = false;
        }
        if (flying) {
            fallSpeed = Math.max(fallSpeed * .88, Math.max(0, -actual.y));
            if ((!driven || f.grounded()) && (supported(maid) || maid.isPassenger() || maid.isSleeping())) {
                flying = false;
                landed = true;
                landingSpeed = (float) Mth.clamp(.13 + fallSpeed * 1.18, .16, .52);
                fallSpeed = 0;
            }
        }
        air += Mth.clamp((flying ? 1 : 0) - air, -.26f, .24f);
        weight += Mth.clamp((driven ? t.load() : 0) - weight, -.22f, .20f);
        landingSpeed = (landingSpeed - .24f * compression) * .69f;
        compression = Mth.clamp(compression + landingSpeed, 0, 1);
        if (compression == 0) landingSpeed = 0;
        double yaw = Math.toRadians(bodyYaw), c = Math.cos(yaw), s = Math.sin(yaw);
        double size = Mth.clamp(maid.getBbHeight() / 1.35, .55, 1.65);
        Vec3 velocity = driven ? f.rootVelocity() : actual.lerp(releaseSpeed, releaseBlend);
        releaseBlend = Math.max(0, releaseBlend - .24f);
        Vec3 accel = driven ? f.rootAcceleration() : Vec3.ZERO;
        // 急转时先让位给惯性，避免主动蹬腿和被动甩动叠加后过伸。
        double calm = 1 - .55 * smooth(.19, .75, velocity.length());
        struggle.step(maid.level().getGameTime(), driven && t.carrying() && flying && !f.grounded(),
                GripViewConfig.STRUGGLE.get() * air * weight * calm);
        // 松手时不再给髋点施加拉力，先让肩胯共同回正，随后膝踝吸收落地的剩余速度。
        previousTurn = turn;
        if (region.leg()) {
            float target = driven && flying ? air * Math.min(1, 1.12f * weight) : 0;
            turnSpeed = Mth.clamp(.58f * turnSpeed + .155f * (target - turn), -.184f, .139f);
            turn = Mth.clamp(turn + turnSpeed, 0, 1);
            if (turn <= 0 || turn >= 1) turnSpeed = 0;
            // 被拎的一侧朝移动的支点收紧，不能和游离腿一起向后甩。旁观时只使用同步的位移。
            Vec3 lead = limit(new Vec3(velocity.x, 0, velocity.z), .36);
            var player = net.minecraft.client.Minecraft.getInstance().player;
            if (player != null && player.getUUID().equals(f.source())) {
                double angle = Math.toRadians(player.getYRot());
                Vec3 facing = new Vec3(-Math.sin(angle), 0, Math.cos(angle));
                if (lastFacing != null) lead = limit(facing.subtract(lastFacing).scale(2.4), .36);
                lastFacing = facing;
            }
            supportLead = supportLead.lerp(lead.scale(target), .74);
        }
        double vx = velocity.x, vz = velocity.z;
        Vec3 error = driven ? t.swing() : Vec3.ZERO;
        // 加速时上身先顺着支点倾斜，活动幅度有上限，腿、头发和尾巴各自保留不同的相位。
        // 速度相同的平移不应持续折腰。抓点加速时重心落后，急停后回摆一次，再逐渐收住。
        Vec3 change = velocity.subtract(previousVelocity);
        previousVelocity = velocity;
        Vec3 drive = limit(new Vec3(change.x, 0, change.z).scale(.73)
                .add(error.x * .045, 0, error.z * .045), .24);
        pendulum.step(drive.scale(3.25 * air * weight / size), .21, .62, .36);
        trunk.step(new Vec3(error.x, 0, error.z).scale(.22 * weight / size)
                .add(vx * .39 * air, 0, vz * .39 * air), .34, .45, .37);
        Vec3 tilt = limit(trunk.value.add(pendulum.value), .50);
        Vec3 lag = new Vec3(-vx * 1.29 - accel.x * 1.80, -velocity.y, -vz * 1.29 - accel.z * 1.80);
        limbs.step(lag.scale(air / size).subtract(trunk.value.scale(.39)), .23, .63, .61);
        tips.step(limbs.value.scale(1.1).add(0, compression * .6, 0), .16, .70, .76);
        double lever = f.grip().x - f.root().x, depth = f.grip().z - f.root().z;
        sideBias += ((float) Mth.clamp((-lever * c - depth * s) / size, -.8, .8) - sideBias) * .24f;
        float lateral = (float) (-tilt.x * c - tilt.z * s);
        float fore = (float) (-tilt.x * s + tilt.z * c);
        float tension = weight * (.42f + .58f * air);
        float bias = sideBias * tension;
        right = lateral + .22f * bias;
        forward = fore + .31f * compression;
        hipRoll = -.48f * lateral + .14f * bias;
        hipPitch = -.54f * fore - .18f * compression;
        arch = .12f * compression;
        // 支撑点到重心的力臂不同，承重侧和自由侧也不同。这里的目标随负载连续变化。
        switch (region.support()) {
            case TAIL -> {
                forward += (.57f + .085f * f.boneId()) * tension;
                hipPitch -= .37f * tension;
                arch += .23f * tension;
            }
            case ARM -> {
                right -= .35f * side * tension + .07f * bias;
                forward -= .17f * tension;
                hipRoll += .23f * side * tension;
                hipPitch += .17f * tension;
                arch += .11f * tension;
            }
            case EAR -> {
                right -= side * (.17f + .033f * f.boneId()) * tension;
                forward += .055f * tension;
                hipRoll += .14f * side * tension;
                hipPitch -= .10f * tension;
                arch += .065f * tension;
            }
            case HEAD -> {
                right = .66f * lateral + .40f * bias;
                forward = .67f * fore + .055f * tension + .29f * compression;
                arch += .08f * tension;
            }
            case CHEST -> {
                right += .33f * bias;
                forward -= .32f * tension;
                hipPitch += .29f * tension;
                arch += .19f * tension;
            }
            case WAIST -> {
                right += .45f * bias;
                forward += .43f * tension;
                hipPitch -= .25f * tension;
                arch += .21f * tension;
            }
            case LEG -> {
                float distal = region.segment() * .5f;
                right = .57f * lateral + (.34f + .11f * distal) * side * tension;
                forward = .48f * fore + (.78f + .46f * distal) * tension + .23f * compression;
                hipRoll -= (.39f + .12f * distal) * side * tension;
                hipPitch += (.26f + .23f * distal) * tension;
                arch += (.18f + .12f * distal) * tension;
            }
        }
        float chest = region == HitRegion.CHEST ? .32f : region.leg() ? .58f : 1;
        float hips = region == HitRegion.WAIST || region.leg() ? .18f : 1;
        right += .116f * struggle.side(1) * chest;
        forward += .084f * struggle.twist(1) * chest;
        hipRoll -= .124f * struggle.side(1) * hips;
        hipPitch += .11f * struggle.nod(1) * hips;
        arch -= .088f * struggle.twist(1) * chest;
    }

    boolean holdsLeg(boolean left) {
        return region.leg() && region.left() == left;
    }

    float inversion(float partial) {
        if (!region.leg()) return 0;
        // 踝部承重时由骨盆整体翻转。抓点越靠近髋，越允许腿的自重改变平衡角。
        float rest = region.segment() == 2 ? 3.10f : region.segment() == 1 ? 3.081f : 3.047f;
        var inertia = pendulum.sample(partial);
        float lag = (float) Math.min(.24, inertia.horizontalDistance() * .62);
        return (rest - lag) * turn(partial);
    }

    float turn(float partial) {
        return Mth.lerp(partial, previousTurn, turn);
    }

    /**
     * 绕髋转过的角度不再重复施加到腰椎。头部保留视线跟随，限制折颈和横向过伸。
     */
    CollisionForceState.Pose jointBend(CollisionForceState.Pose pose, float partial) {
        float distal = region.segment() * .5f;
        float factor = Math.min(turn(partial) * 1.8f, load(partial) * (.42f + .58f * air(partial)));
        float lean = pose.right() - (.34f + .11f * distal) * side * factor;
        float flex = pose.forward() - (.78f + .46f * distal) * factor;
        float settled = (float) smooth(.40, .95, turn(partial));
        float headX = pose.headRight() + (.34f + .11f * distal) * side * factor * .58f;
        float headZ = pose.headForward() + (.78f + .46f * distal) * factor * .32f;
        return new CollisionForceState.Pose(Mth.clamp(lean, -.38f, .38f), Mth.clamp(flex, -.34f, .42f),
                Mth.clamp(headX, -.28f, .28f), Mth.clamp(headZ, -.31f, .31f),
                pose.arms(), pose.offsetRight(), pose.offsetForward(), pose.twist() * (1 - .60f * settled), pose.headTwist(),
                pose.hipRight(), pose.hipForward());
    }

    /**
     * 支撑腿顺着髋的翻转弧线伸直，向上和向下两种姿态间不经过长度为零的向量。
     */
    float legGrip() {
        return region.leg() ? weight * Math.min(1, .32f + air) : 0;
    }

    float extension() {
        return region.segment() == 0 ? .987f : region.segment() == 1 ? .999f : .99992f;
    }

    void raisedLeg(org.joml.Vector3f direction, float c, float s, float sign, float length, float blend) {
        float angle = inversion(1);
        float pivot = (float) Math.sin(angle);
        float out = sign * .9695f * pivot;
        float fore = -.245f * pivot;
        float y = -(float) Math.cos(angle);
        float x = c * out - s * fore + .48f * (float) supportLead.x;
        float z = s * out + c * fore + .48f * (float) supportLead.z;
        float k = length * extension() / (float) Math.sqrt(x * x + y * y + z * z);
        direction.mul(1 - blend).add(x * k * blend, y * k * blend, z * k * blend);
    }

    /**
     * 自由腿随髋翻过侧面后屈膝，不能把倒吊时的另一条腿强行扯向地面。
     */
    void freeLeg(org.joml.Vector3f direction, float c, float s, float sign, float length, float reach) {
        var kick = struggle.sample(false, sign > 0);
        var drift = drift(1);
        var tip = trailing(1);
        float angle = turn(1) * 2.34f;
        float spread = (float) Math.sin(angle);
        float down = (float) Math.cos(angle);
        float out = (.105f * sign + .07f * side + kick.out()) * down - .65f * side * spread;
        float fore = (float) (-.14 + .12 * sign * side + .19 * drift.y + .16 * sign * (tip.x * c + tip.z * s))
                + kick.fore() + .43f * spread;
        direction.set((float) drift.x + c * out - s * fore, -down, (float) drift.z + s * out + c * fore);
        if (direction.lengthSquared() < .00001f) direction.set(c * sign, 0, s * sign);
        direction.normalize(length * Math.max(.59f, reach - .16f * turn(1) - kick.tuck()));
    }

    float air(float t) {
        return Mth.lerp(t, priorAir, air);
    }

    float hipSide(float t) {
        return Mth.lerp(t, lastRoll, hipRoll) * (1 - .91f * turn(t));
    }

    float hipFore(float t) {
        return Mth.lerp(t, lastPitch, hipPitch) * (1 - .91f * turn(t));
    }

    float curve(float t) {
        return Mth.lerp(t, lastArch, arch) * (1 - .85f * turn(t));
    }

    CollisionForceState.Pose bend(CollisionForceState.Pose base, float t) {
        float x = Mth.lerp(t, lastRight, right), z = Mth.lerp(t, lastForward, forward);
        float preserve = 1 - .86f * Math.max(air(t), load(t));
        float roll = Mth.clamp(x + preserve * base.right(), -.86f, .86f);
        float pitch = Mth.clamp(z + preserve * base.forward(), -.86f, region.leg() ? 1.42f : 1.00f);
        // 头顶或耳朵承重时颈部略微伸展，抵消悬空后持续低头看向玩家造成的额外前倾。
        float neck = region == HitRegion.HEAD || region.ear() ? .16f * air(t) * load(t) : 0;
        float headMotion = region == HitRegion.HEAD || region.ear() ? 0 : 1;
        float twist = struggle.twist(t);
        float nod = struggle.neck(t);
        return new CollisionForceState.Pose(roll, pitch,
                base.headRight() - x * .58f + .12f * nod,
                base.headForward() - z * (region.leg() ? .32f : .64f) - neck + .095f * twist * headMotion,
                base.arms(), base.offsetRight() * preserve, base.offsetForward() * preserve,
                base.twist() * preserve + .22f * x + .13f * twist, base.headTwist() - .18f * twist * headMotion,
                base.hipRight() * preserve, base.hipForward() * preserve);
    }

    float load(float t) {
        return Mth.lerp(t, priorWeight, weight);
    }

    float landing(float t) {
        return Mth.lerp(t, priorCompression, compression);
    }

    Vec3 drift(float t) {
        return limbs.sample(t);
    }

    Vec3 trailing(float t) {
        return tips.sample(t);
    }

    Vec3 speed() {
        return trunk.velocity;
    }

    float tailWeight() {
        return Mth.clamp(air * weight * (.38f - .49f * (float) limbs.value.y) + compression * .24f, 0, .54f);
    }

    boolean falling() {
        return flying;
    }

    boolean legResponse() {
        return flying || priorAir > 0 || previousTurn > 0 || priorCompression > .002f || landing();
    }

    boolean landing() {
        return landed && compression > .002f;
    }

    boolean active() {
        return flying || weight > 0 || priorWeight > 0 || priorAir > 0 || previousTurn > 0 || landing()
                || priorCompression > .002f || tips.value.lengthSqr() + tips.velocity.lengthSqr() > .00005;
    }
}
