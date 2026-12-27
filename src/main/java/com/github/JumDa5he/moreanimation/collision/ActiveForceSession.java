package com.github.JumDa5he.moreanimation.collision;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackFootprint;
import com.github.JumDa5he.moreanimation.sack.SackPhysics;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

import static com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig.*;
import static com.github.JumDa5he.moreanimation.collision.SustainedForceMath.*;

/**
 * 单次长按只建立一个会话。保存标识与数值，卸载后不再持有实体或世界。
 */
final class ActiveForceSession {
    static final int TIMEOUT = 32;
    final UUID id = UUID.randomUUID();
    final UUID source, target;
    final ResourceKey<Level> dimension;
    final int targetId, boneId, stamp, interactionStamp;
    final long requestId, start;
    final boolean pull, shell;
    final LiftConstraint lift;
    boolean sleeping;
    final String bone;
    final HitRegion region;
    final MaidSackState sack;
    final Vec3 initial, local, restPoint, restPivot;
    final View view;
    final double radius, depth;
    Vec3 anchor, grip, force = Vec3.ZERO, torque = Vec3.ZERO, rootVelocity = Vec3.ZERO;
    Vec3 rootCommand = Vec3.ZERO;
    final RootMotion step = new RootMotion();
    private Vec3 pushDirection, sampledLocal, anchorVelocity = Vec3.ZERO;
    private Vec3 dragAngles = Vec3.ZERO, axialDirection;
    private final Vec3 initialEyeOffset;
    private Vec3 root, previousEye, previousVelocity = Vec3.ZERO, acceleration = Vec3.ZERO;
    private boolean grounded, navigationPaused;
    private double axialTravel, interactionDistance;
    long heartbeat, lastInput, lastSync;
    int sequence;
    double displacement, supportLoad, transfer;
    private float sackLoad;
    private ForceSessionFrame lastPublished;
    private String reaction;
    MaidAnimationData.ExpressionFrame expression;

    ActiveForceSession(ServerPlayer player, EntityMaid maid, long requestId, boolean pull,
                       ActivePushPullTarget.Claim hit, CollisionImpactPacket.ManualContact contact, View view,
                       ActivePushPullTarget.Span span) {
        source = player.getUUID();
        target = maid.getUUID();
        dimension = maid.level().dimension();
        targetId = maid.getId();
        boneId = hit.boneId();
        stamp = ActivePushPullTarget.modelStamp(maid);
        interactionStamp = hit.modelStamp();
        start = heartbeat = maid.level().getGameTime();
        lastInput = start - 32;
        lastSync = start;
        this.requestId = requestId;
        this.pull = pull;
        bone = contact.bone();
        region = hit.region();
        sack = MaidSackState.of(maid);
        shell = boneId == SackFootprint.SHELL_HIT;
        this.view = view;
        sleeping = maid.isSleeping();
        lift = pull && region.loadBearing() && !sack.active() ? new LiftConstraint(maid, hit, span, view.forward().y) : null;
        transfer = region.appendage() ? 0 : 1;
        initial = anchor = grip = shell ? contact.point() : maid.position().add(hit.offset());
        root = maid.position();
        previousEye = view.eye();
        initialEyeOffset = previousEye.subtract(root);
        interactionDistance = previousEye.distanceTo(anchor);
        grounded = supported(maid);
        navigationPaused = ForceMovement.canPauseNavigation(maid);
        depth = Mth.clamp(hit.rayDistance(), .25, ACTIVE_DISTANCE.get());
        radius = radius(region, MAX_GRIP_OFFSET.get());
        pushDirection = horizontal(view.forward()).normalize();
        if (pushDirection.lengthSqr() < .5) pushDirection = new Vec3(view.right().z, 0, -view.right().x);
        axialDirection = pull ? pushDirection.scale(-1) : pushDirection;
        double yaw = CollisionContacts.bodyYaw(maid);
        if (shell) {
            local = restPoint = SackFootprint.localContact(maid, start, initial);
            restPivot = SackFootprint.localContact(maid, start, contact.pivot());
        } else {
            local = contact.localPoint();
            restPoint = rotate(hit.offset(), -yaw);
            restPivot = rotate(hit.pivotOffset(), -yaw);
        }
        sampledLocal = restPoint;
    }

    /**
     * 把实体的真实平移同时加到锚点和目标，保留原有弹簧误差与局部速度。
     */
    void rebase(Vec3 position) {
        if (root.equals(position)) return;
        Vec3 delta = position.subtract(root);
        anchor = anchor.add(delta);
        if (lift == null || !lift.overridesGround()) grip = grip.add(delta);
        root = position;
    }

    void measureMotion(Vec3 actual) {
        acceleration = actual.subtract(previousVelocity);
        rootVelocity = actual;
    }

    void receive(EntityMaid maid, int seq, Vec3 anchorOffset, int reachSteps, long now) {
        if (seq <= sequence || now - lastInput < sendInterval() || !ActivePushPullTarget.finite(anchorOffset)) return;
        // 只接受围绕初始目标、初始绑定部位的有界提示。套袋外壳姿态由服务端精确求出。
        if (!shell) {
            double yaw = CollisionContacts.bodyYaw(maid);
            Vec3 proposed = rotate(anchorOffset, -yaw);
            // 卧姿的碰撞盒会压低到床面，骨链本身仍是完整长度。
            double allowance = lift == null ? radius + .55 :
                    Math.min(3.1, maid.getDimensions(Pose.STANDING).height() * 1.85);
            if (anchorOffset.lengthSqr() > 16 || proposed.distanceToSqr(restPoint) > allowance * allowance
                    || maid.getBoundingBox().inflate(1.5).distanceToSqr(maid.position().add(anchorOffset)) > 0) return;
            double dt = Mth.clamp(now - lastInput, 1, 8);
            sampledLocal = approach(sampledLocal, proposed, (lift == null ? .18 : .28) * dt);
        }
        if (lift != null) lift.reach.select(reachSteps);
        sequence = seq;
        heartbeat = lastInput = now;
    }

    void advance(ServerPlayer player, EntityMaid maid, long now) {
        previousVelocity = rootVelocity;
        grounded = supported(maid);
        navigationPaused = SustainedForceSessions.navigationPaused(maid);
        double age = Math.max(0, now - start);
        double ramp = Mth.clamp(age / 6., 0., 1.);
        ramp *= ramp * (3 - 2 * ramp);
        Vec3 previous = anchor;
        Vec3 pivot, rest;
        if (shell) {
            anchor = SackFootprint.worldContact(maid, now, restPoint);
            pivot = SackFootprint.worldContact(maid, now, restPivot);
            rest = anchor;
        } else {
            double yaw = Math.toRadians(CollisionContacts.bodyYaw(maid));
            double c = Math.cos(yaw), sin = Math.sin(yaw);
            var pos = maid.position();
            anchor = approach(anchor, rotatedOffset(pos, sampledLocal, c, sin), .23);
            pivot = rotatedOffset(pos, restPivot, c, sin);
            rest = rotatedOffset(pos, restPoint, c, sin);
        }
        anchorVelocity = anchorVelocity.lerp(limited(anchor.x - previous.x, anchor.y - previous.y, anchor.z - previous.z, .23), .45);
        var profile = LocalImpactProfile.of(region);
        double gain = profile.magnitude(pull) * region.multiplier();
        Vec3 eye = player.getEyePosition();
        interactionDistance = eye.distanceTo(anchor);
        Vec3 line = rest.subtract(eye);
        Vec3 look = aim(player);
        // 推进沿视线施力。若始终沿玩家到抓点的连线推，初始的微小侧偏会随行走距离不断放大。
        if (!pull && !shell && navigationPaused && look.horizontalDistanceSqr() > .04) {
            Vec3 forward = horizontal(look).normalize();
            double ahead = line.dot(forward);
            if (ahead > 0) {
                Vec3 side = horizontal(line).subtract(forward.scale(ahead));
                line = forward.subtract(limit(side.scale(.48), .32));
            }
        }
        pushDirection = steer(pushDirection, line);
        axialDirection = pull ? pushDirection.scale(-1) : pushDirection;
        // 视角取已有的服务端玩家转向。绝对角度可停留，越过世界朝向的正负一百八十度也连续。
        Vec3 angles = view.dragAngles(look, dragAngles);
        dragAngles = dragAngles.lerp(angles, .58);
        double sensitivity = shell ? 1 : region.ear() ? 2.45 : region == HitRegion.TAIL ? 2.10 : 1.75;
        double scale = Math.PI / 180 * (shell ? depth : Math.max(depth, 1.25)) * sensitivity;
        Vec3 drag = limited(dragAngles.x * scale, dragAngles.y * scale, dragAngles.z * scale, radius);
        // 只考虑玩家相对女仆的前后距离变化及当前走动意图，不累计从按下起走过的路。
        Vec3 relative = eye.subtract(root).subtract(initialEyeOffset);
        double stride = Mth.clamp(projection(eye, previousEye, axialDirection) * 9., 0, .65);
        previousEye = eye;
        axialTravel = Mth.lerp(.35, axialTravel, Mth.clamp(relative.dot(axialDirection) + stride, 0, 1.5));
        double preload = Math.min(radius * .56, (shell ? .17 : region.ear() ? .065 : .22) + axialTravel * .34);
        Vec3 offset = limited((drag.x + axialDirection.x * preload) * ramp, (drag.y + axialDirection.y * preload) * ramp,
                (drag.z + axialDirection.z * preload) * ramp, radius);
        if (sleeping) offset = horizontal(offset);
        Vec3 goal = rest.add(offset);
        if (lift != null) {
            goal = lift.target(this, player, maid, eye, look, goal, age, grounded);
            lift.sampleTurn(player, maid, now);
            updateReaction(maid, now);
            sleeping = maid.isSleeping();
            navigationPaused = SustainedForceSessions.navigationPaused(maid);
        }
        boolean raised = lift != null && lift.overridesGround();
        Vec3 next = approach(grip, goal, raised && lift.carrying
                ? Math.max(MAX_GRIP_SPEED.get() * 1.7, lift.horizontalLimit() + .16)
                : MAX_GRIP_SPEED.get() * (raised ? 1.70 : 1));
        grip = raised ? next : rest.add(limit(next.subtract(rest), radius));
        // 基础压力独立于骨骼追上目标后的残差。阻尼取相对实体的速度，行走不会把抓点拉回原地。
        double pressure = pull ? Math.min(MAX_PULL_FORCE.get(), .43 + axialTravel * .35) : PUSH_FORCE.get();
        Vec3 elastic = combine(grip.subtract(anchor), PULL_SPRING.get(), anchorVelocity, -PULL_DAMPING.get());
        double liftLoad = lift == null ? 0 : lift.load;
        double axial = pressure * (1 - .96 * liftLoad);
        Vec3 drive = liftLoad > 0 ? combine(axialDirection, axial, lift.swing, .46 * liftLoad).add(0, .94 * liftLoad, 0)
                : axialDirection.scale(axial);
        double intensity = gain * ramp;
        Vec3 desired = limited((drive.x + elastic.x * .62) * intensity, (drive.y + elastic.y * .62) * intensity,
                (drive.z + elastic.z * .62) * intensity, pull ? MAX_PULL_FORCE.get() : Math.max(PUSH_FORCE.get(), .01) * 1.45);
        if (sleeping) desired = horizontal(desired);
        if (sack.active() && SackPhysics.of(maid).groundedPose()) {
            desired = new Vec3(desired.x * .30, desired.y * .08, desired.z * .30);
        }
        force = approach(force, desired, .15);
        torque = limit(anchor.subtract(pivot).cross(force), .45);
        if (region.appendage()) {
            double bend = Math.max(anchor.distanceTo(rest), grip.distanceTo(rest)) / radius;
            double tension = force.length() / Math.max(.05, pull ? MAX_PULL_FORCE.get() : PUSH_FORCE.get());
            if (region.ear()) {
                double intent = Mth.clamp(.32 + dragAngles.length() * .116 + axialTravel * 1.55, 0, 1);
                bend = Math.min(bend, intent);
                tension = Math.min(tension, intent);
            }
            double share = transmission(region, boneId, age, bend, tension);
            transfer += (Math.max(share, liftLoad) - transfer) * .34;
        }
        if (sack.active()) {
            sackLoad += (float) (force.horizontalDistance() * .085);
            if (now > start && (now - start) % 6 == 0) {
                SackPhysics.sustained(maid, force.x, force.z, sackLoad);
                sackLoad = 0;
            }
        }
        planRoot(maid, age);
    }

    /**
     * 一次长按只抽一次。轻触、收紧和擦地不反复抽签，表情不占用动作或改写手动表情。
     */
    private void updateReaction(EntityMaid maid, long now) {
        boolean active = lift.carrying && LIFT_REACTIONS.get() && !maid.isSleeping();
        if (active && !grounded && reaction == null) {
            reaction = switch (maid.getRandom().nextInt(3)) {
                case 0 -> "afraid";
                case 1 -> "sosad";
                default -> "";
            };
        }
        if (reaction == null || reaction.isEmpty() || active == (expression != null)) return;
        expression = active ? new MaidAnimationData.ExpressionFrame(reaction, MaidAnimationData.LIFT_EXPRESSION, now, 0) : null;
        MaidAnimationData.syncExpression(maid);
    }

    private void planRoot(EntityMaid maid, double age) {
        if (!grounded || lift != null && lift.overridesGround() || !ForceMovement.rootAllowed(maid)) {
            rootCommand = Vec3.ZERO;
            supportLoad = 0;
            return;
        }
        double share = switch (region) {
            case HEAD -> .40;
            case WAIST -> 1.;
            case CHEST -> .90;
            case EAR_LEFT, EAR_RIGHT, TAIL -> transfer;
            default -> region.leg() ? .92 : .72;
        };
        double carry = region == HitRegion.HEAD || region.ear()
                ? Mth.clamp((dragAngles.length() - 13) / 16 + axialTravel * 2, 0, 1) : 1;
        // 末端可先弯曲。接近局部极限或持续牵引时，剩余负载经上级传到支撑脚。
        double stretch = Mth.clamp(grip.subtract(anchor).horizontalDistance() / radius, 0, 1);
        double strain = Mth.clamp((age - 6) / 15 + stretch * .55, 0, 1);
        double load = force.horizontalDistance() * (region.appendage() ? share : Mth.lerp(strain, share, .65 + .35 * share)) * carry;
        supportLoad = Mth.lerp(.19, supportLoad, load);
        Vec3 wanted = Vec3.ZERO;
        // 支撑首先吸收作用力；已在行走的支撑脚更易迈步。最大值同时受本体移动属性约束。
        double threshold = maid.walkAnimation.speed() > .12 ? .155 : .19;
        if (age >= 7 && supportLoad > threshold) {
            double max = Math.min(MAX_ROOT_SPEED.get(), Math.max(0,
                    maid.getAttributeValue(Attributes.MOVEMENT_SPEED) * .40));
            max *= region.ear() ? share : .4 + .6 * share;
            wanted = horizontal(force).normalize().scale(max * Mth.clamp((supportLoad - threshold) * 3.8, 0., 1.));
        }
        rootCommand = approach(rootCommand, wanted, .014);
    }

    static int sendInterval() {
        return Math.max(2, (int) Math.ceil(20. / UPDATE_RATE.get()));
    }

    ForceSessionFrame frame(long now, boolean ended) {
        var traction = new ForceSessionFrame.Traction((float) transfer, lift == null ? 0 : (float) lift.extension,
                lift == null ? 0 : (float) lift.load, lift == null ? Vec3.ZERO : lift.swing,
                lift != null && lift.carrying, lift != null && lift.thrown);
        return new ForceSessionFrame(id, source, targetId, target, requestId, now, start, pull, ended, region, boneId,
                bone, interactionStamp, local, initial, anchor, grip, force, torque, rootVelocity, displacement, radius,
                (int) Math.max(0, TIMEOUT - (now - heartbeat)), dragAngles, axialDirection, root,
                acceleration, interactionDistance, grounded, navigationPaused && !ended, traction);
    }

    boolean shouldPublish(long now) {
        if (now - lastSync < sendInterval()) return false;
        if (lastPublished == null || now - lastSync >= 12) return true;
        var traction = lastPublished.traction();
        return grounded != lastPublished.grounded() || navigationPaused != lastPublished.navigationPaused()
                || Math.abs(transfer - traction.transfer()) > .008
                || lift != null && (lift.carrying != traction.carrying() || Math.abs(lift.load - traction.load()) > .008
                || Math.abs(lift.extension - traction.extension()) > .008 || lift.swing.distanceToSqr(traction.swing()) > .0001)
                || Math.abs(interactionDistance - lastPublished.interactionDistance()) > .02
                || dragAngles.distanceToSqr(lastPublished.dragAngles()) > .04
                || axialDirection.distanceToSqr(lastPublished.axialDirection()) > .0001
                || anchor.distanceToSqr(lastPublished.anchor()) > .0001 || grip.distanceToSqr(lastPublished.grip()) > .0001
                || force.distanceToSqr(lastPublished.force()) > .0001 || torque.distanceToSqr(lastPublished.torque()) > .000025
                || rootVelocity.distanceToSqr(lastPublished.rootVelocity()) > .000025
                || Math.abs(displacement - lastPublished.displacement()) > .01;
    }

    ForceSessionFrame publish(long now) {
        lastSync = now;
        return lastPublished = frame(now, false);
    }
}
