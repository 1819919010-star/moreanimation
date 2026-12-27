package com.github.JumDa5he.moreanimation.collision;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

import static com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig.*;
import static com.github.JumDa5he.moreanimation.collision.SustainedForceMath.*;

/**
 * 长按会话中的单向牵引约束。抓点先收紧骨链，余下行程才用于承重。
 */
final class LiftConstraint {
    private final HitRegion region;
    private final HitRegion.Support support;
    private final Vec3 localBase;
    private final double length, startY, takeUp, rise, travelPerDegree, startPitch;
    private Vec3 origin, eyeAtStart, previousEye, previousOffset;
    private Vec3 motion = Vec3.ZERO, lead = Vec3.ZERO;
    private Vec3 bias = Vec3.ZERO;
    private final boolean fromRest;
    private double travel, charge, trim, ceiling, goalY, climb;
    final GripReach reach = new GripReach();
    private boolean armed;
    boolean carrying, thrown;
    long wokenAt = Long.MIN_VALUE;
    private long previousTurn = Long.MIN_VALUE;
    private float yaw, pitch;
    private final TurnWindow turns = new TurnWindow();
    private final BodyOrbit orbit = new BodyOrbit();
    private final FlightDescent descent = new FlightDescent();
    private final GripImpactMotion stroke = new GripImpactMotion();
    private int swingTicks;
    private double tilt;
    private int airTicks, tautTicks;
    double extension, load;
    Vec3 swing = Vec3.ZERO;

    LiftConstraint(EntityMaid maid, ActivePushPullTarget.Claim hit, ActivePushPullTarget.Span span, double forwardY) {
        startPitch = Math.asin(Mth.clamp(forwardY, -1, 1));
        region = hit.region();
        support = region.support();
        fromRest = ForceMovement.seatedOrSleeping(maid);
        double height = Mth.clamp(maid.getDimensions(Pose.STANDING).height(), .7, 2.4);
        double min = height * .035;
        double max = height * support.maxLength;
        // 客户端只提示模型尺寸，不能传入升力、目标位置或速度。异常数据退回按区域估计的尺寸。
        Vec3 base = span.base();
        double reach = span.length();
        if (!ActivePushPullTarget.finite(base) || !Double.isFinite(reach) || reach < .01 || reach > max * 1.25
                || base.distanceTo(hit.offset()) > reach + .06 || base.horizontalDistance() > height * .75
                || base.y < -.1 || base.y > height * 1.35) {
            base = new Vec3(0, height * support.level, 0);
            reach = base.distanceTo(hit.offset());
        }
        length = Mth.clamp(reach, min, max);
        Vec3 baseLocal = rotate(base, -CollisionContacts.bodyYaw(maid));
        // 卧姿的水平投影包含躯干长度，改用站姿同侧的解剖偏移，避免起身后突然侧移。
        if (maid.isSleeping()) {
            double width = switch (support) {
                case ARM -> .13;
                case LEG, EAR -> .085;
                default -> 0;
            };
            baseLocal = new Vec3((region.left() ? 1 : -1) * height * width, base.y, support == HitRegion.Support.TAIL ? -height * .13 : 0);
        }
        localBase = baseLocal;
        startY = hit.offset().y;
        double stand = fromRest
                ? Math.max(0, height * support.level - base.y) : 0;
        double pivot = base.y - startY + stand;
        // 收紧所需的操作行程与骨骼可达的实际升幅分离。耳尖和头部需明确上提，颈部无需为此伸长。
        rise = switch (support) {
            case ARM -> Mth.clamp(pivot + length * .94, .18, 1.95);
            case TAIL -> Mth.clamp(pivot + length * .83, .16, 1.95);
            case LEG -> Mth.clamp(pivot + length * (region.segment() == 0 ? .86 : .99), .18, 2.05);
            case EAR -> Mth.clamp(stand + .08 + .30 * length, .08, .65);
            case HEAD -> Mth.clamp(stand + .07, .07, .62);
            case CHEST -> Mth.clamp(stand + .095, .095, .55);
            case WAIST -> Mth.clamp(stand + .12, .12, .52);
        };
        takeUp = switch (support) {
            case ARM, TAIL -> Math.max(.27 + length * .16, rise);
            // 翻转需要的鞋面行程不应增加玩家上提视角的负担。
            case LEG -> Mth.clamp(.42 + .63 * (pivot + length * (.12 + .28 * region.segment())), .53, 1.40);
            case EAR -> .93 + .075 * hit.boneId() + .26 * stand;
            case HEAD -> .79 + .23 * stand;
            case CHEST -> .73 + .25 * stand;
            case WAIST -> .70 + .24 * stand;
        };
        travelPerDegree = Mth.clamp(.076 + .012 * hit.rayDistance(), .081, .113);
    }

    /**
     * 视角只决定相对行程。玩家走动、跳跃、飞行改变整个悬挂支点的位置，不消耗上提高度。
     */
    Vec3 target(ActiveForceSession s, ServerPlayer player, EntityMaid maid, Vec3 eye, Vec3 look,
                Vec3 normal, double age, boolean supported) {
        if (!ForceMovement.liftAllowed(maid)) {
            clear();
            return normal;
        }
        double pitch = Math.toDegrees(Math.asin(Mth.clamp(look.y, -1, 1)) - startPitch);
        if (!armed) {
            // 耳、头、胸腰的普通推拉保留原有局部动作，不在轻微抬头时提前接管。
            double onset = switch (support) {
                case EAR -> 6.2;
                case HEAD, CHEST, WAIST -> 6.3;
                default -> 1.2;
            };
            if ((pitch < onset && eye.y - s.view.eye().y < .12)
                    || !supported && !ForceMovement.seatedOrSleeping(maid)) return normal;
            origin = maid.position();
            eyeAtStart = s.view.eye();
            previousEye = ForcePressCapture.previousEye(player, eye);
            armed = true;
        }
        motion = limited(eye.x - previousEye.x, eye.y - previousEye.y, eye.z - previousEye.z, 1.35);
        previousEye = eye;
        double lift = LIFT_HEIGHT.get();
        double requested = Math.max(0, (pitch - .85) * travelPerDegree);
        double near = region.arm() || region.leg()
                ? smooth(.18, .47, -s.view.forward().y) * (1 - smooth(2.35, 3.05, s.depth)) : 0;
        requested -= near * .16 * Math.max(0, requested - takeUp);
        requested = fromRest ? Math.min(takeUp + lift, requested) : liftTravel(region, requested, takeUp, lift);
        double speed = MAX_GRIP_SPEED.get() * 1.5;
        travel += Mth.clamp(requested - travel, -speed, speed);
        // 在跳跃中按下、落地后才绷紧时，先把支点基准落回脚下，避免把离地前的一段跳高扣掉。
        if (!carrying && supported && player.onGround() && eye.y < eyeAtStart.y && eye.y >= eyeAtStart.y - 1.5)
            eyeAtStart = new Vec3(eyeAtStart.x, eye.y, eyeAtStart.z);
        double altitude = eye.y - eyeAtStart.y;
        double liftTravel = travel + altitude;
        if (liftTravel < .0001 && !carrying && travel < .0001) {
            clear();
            return normal;
        }
        double pull = carrying && !supported ? Math.max(takeUp, liftTravel) : liftTravel;
        extension = smooth(0, takeUp, pull);
        double stretched = smooth(.55, 1.02, pull / takeUp);
        double measured = s.anchor.y - maid.getY() - startY;
        double engaged = smooth(.16, .70, measured / rise);
        double effort = stretched * smooth(2, 7, age) * (.88 + .12 * engaged);
        charge += Mth.clamp(effort - charge, -.26, region.appendage() ? .16 : .22);
        // 飞行中按住到确认长按之间，玩家可能已经升高一格以上。把这段已拉紧的行程计入负载。
        boolean ascending = !carrying && player.getAbilities().flying && altitude > .18
                && (motion.y > .04 || altitude >= takeUp && motion.y >= 0);
        if (ascending) charge = Math.max(charge, stretched * smooth(.18, .72, altitude));
        // 真正离地后允许随玩家降到原先所在的平台以下。上方探测和原版碰撞仍以女仆当前位置为准。
        double requestedY = origin.y + liftTravel - takeUp;
        ceiling = origin.y + altitude + lift;
        if (requestedY > maid.getY() || carrying) {
            var box = maid.getDimensions(Pose.STANDING).makeBoundingBox(maid.position()).deflate(.001);
            double margin = Math.max(.18, startY + rise - box.getYsize() + .08);
            double query = Mth.clamp(ceiling - maid.getY() + margin, 0, 6);
            double room = Shapes.collide(Direction.Axis.Y, box, maid.level().getBlockCollisions(maid, box.expandTowards(0, query, 0)), query);
            ceiling = Math.min(ceiling, maid.getY() + Math.max(0, room - margin));
        }
        double targetY = Math.min(requestedY, ceiling);
        boolean heightAvailable = targetY > maid.getY() + .025;
        boolean special = ForceMovement.seatedOrSleeping(maid);
        tautTicks = heightAvailable && charge > .5 ? Math.min(tautTicks + 1, 8) : 0;
        boolean taut = engaged > .47 || special || length < .15 || tautTicks >= 7 || ascending && pull >= takeUp;
        if (!carrying && taut && heightAvailable && charge > .83 && (supported || special)) {
            Vec3 previous = maid.position();
            if (ForceMovement.detach(maid, this)) {
                var shift = maid.position().subtract(previous);
                origin = origin.add(shift);
                ceiling += shift.y;
                targetY += shift.y;
                s.rebase(maid.position());
                carrying = true;
            }
        }
        if (carrying && supported && liftTravel < takeUp * .91 && targetY < maid.getY() - .025) carrying = false;
        load = carrying ? Math.max(charge, smooth(.7, 1, pull / takeUp)) : charge * .80;
        double correction = carrying ? Mth.clamp(rise - measured, -.32, .26) * .82 : 0;
        // 髋部转动会把靴底翻到上方。这段行程不是身体再次上升，翻身过半再按实际鞋面微调。
        if (region.leg()) correction = carrying ? Mth.lerp(smooth(5, 14, airTicks),
                -.045 * region.segment(), Mth.clamp(rise - measured, -.26, .10) * .49) : 0;
        trim += Mth.clamp((correction - trim) * .23, -.035, .035);
        double raisedY = Math.min(ceiling, targetY + trim * smooth(0, .32, liftTravel - takeUp));
        // 低帧率下几次上升可能合在一刻送达。真实的脚部抓点仍在下方时，先收近再放回正常距离。
        double assist = carrying && player.getAbilities().flying && motion.y >= 0
                ? climbAssist(eye.distanceTo(s.anchor), SESSION_DISTANCE.get(), origin.y + altitude - maid.getY()) : 0;
        climb = Math.max(assist, climb - .14);
        return steerGrip(s, maid, player, eye, normal, raisedY);
    }

    /**
     * 以当前偏航角转动支点。初次抓到的偏心保留在肩、髋和尾根，不让旧屏幕平面钉住实体。
     */
    private Vec3 steerGrip(ActiveForceSession s, EntityMaid maid, ServerPlayer player, Vec3 eye,
                           Vec3 normal, double raisedY) {
        double angle = Math.toRadians(player.getYRot());
        Vec3 forward = new Vec3(-Math.sin(angle), 0, Math.cos(angle));
        Vec3 right = new Vec3(-forward.z, 0, forward.x);
        double dx = origin.x - eyeAtStart.x, dz = origin.z - eyeAtStart.z;
        // 半径跟随本次滚轮选择。原地转向时不再自动收臂，有墙时让原版碰撞截断真实位移。
        double turn = carrying && previousTurn != Long.MIN_VALUE ? Mth.wrapDegrees(player.getYRot() - yaw) : 0;
        double distance = reach.step(Math.sqrt(dx * dx + dz * dz), s.anchor.y - eye.y, SESSION_DISTANCE.get(), climb);
        double bodyAngle = Math.toRadians(CollisionContacts.bodyYaw(maid));
        double c = Math.cos(bodyAngle), sin = Math.sin(bodyAngle);
        Vec3 base = new Vec3(c * localBase.x - sin * localBase.z, 0, sin * localBase.x + c * localBase.z);
        Vec3 outward = switch (support) {
            case ARM -> limited(base.x * .55, 0, base.z * .55, length * .23);
            case LEG -> {
                // 翻身期间先给膝盖留出外摆空间，受力线绷紧后鞋面回到同侧髋点正上方。
                double side = region.left() ? 1 : -1;
                double taut = smooth(2, 12, airTicks);
                double out = Mth.lerp(taut, .38, region.segment() == 0 ? .15 : .035);
                double x = side * length * out, z = length * .08 * (1 - taut);
                yield new Vec3(c * x - sin * z, 0, sin * x + c * z);
            }
            default -> {
                double x = s.restPoint.x - localBase.x, z = s.restPoint.z - localBase.z;
                double max = switch (support) {
                    case TAIL -> length * .34;
                    case EAR -> .17;
                    case HEAD -> .24;
                    default -> .095;
                };
                yield limited(c * x - sin * z, 0, sin * x + c * z, max);
            }
        };
        double side = fromRest ? Mth.clamp((dx * s.view.right().x + dz * s.view.right().z) * .28, -.16, .16) : 0;
        Vec3 target = combine(forward, distance, right, side);
        // 速度前馈只取玩家主动的变化，不放大女仆自身转身引起的肩、尾根位移。
        Vec3 change = Vec3.ZERO;
        // 只给真实转动提前量。径向调整由位置误差接管，滚轮不会积累甩出速度。
        if (previousOffset != null) {
            double radial = target.horizontalDistance() - previousOffset.horizontalDistance();
            change = limited(target.x - previousOffset.x - forward.x * radial, 0,
                    target.z - previousOffset.z - forward.z * radial, SWING_SPEED.get());
        }
        previousOffset = target;
        if (carrying && !fromRest && climb < .02 && airTicks >= 3) {
            // 对准上一帧真实交点。不能将肢体摆动和网络采样误差作为新的出手速度。
            Vec3 offsetNow = horizontalDelta(s.anchor, maid.position());
            Vec3 measured = gripBias(offsetNow, forward, right, distance);
            bias = approach(bias, measured, .32, .085);
        } else bias = limited(base.x * .43 + outward.x * .42, 0, base.z * .43 + outward.z * .42, .17);
        Vec3 relative = horizontalDelta(maid.position(), eye);
        swing = limit(carryError(relative, target.subtract(bias), Math.abs(turn) > 90 ? turn : turns.rate()), 2.05);
        lead = change;
        if (lead.dot(swing) < 0 && swing.lengthSqr() > 1) lead = Vec3.ZERO;
        goalY = raisedY;
        // 支点不能跑到身体另一端，急转时把超出可达范围的行程留给实体追随。
        Vec3 sway = limited(swing.x * .46, 0, swing.z * .46, .52);
        double pointX = maid.getX() + base.x + outward.x + sway.x;
        double pointZ = maid.getZ() + base.z + outward.z + sway.z;
        double pointY = (carrying ? raisedY : maid.getY()) + startY + rise * extension;
        double blend = smooth(0, .86, extension);
        return new Vec3(Mth.lerp(blend, normal.x, pointX), Mth.lerp(blend, normal.y, pointY),
                Mth.lerp(blend, normal.z, pointZ));
    }

    private void clear() {
        descent.clear();
        stroke.clear();
        swingTicks = 0;
        armed = carrying = false;
        climb = load = charge = travel = extension = trim = 0;
        reach.reset();
        tautTicks = 0;
        previousOffset = null;
        motion = lead = swing = bias = Vec3.ZERO;
    }

    boolean overridesGround() {
        return carrying || armed && extension > .08;
    }

    boolean woken() {
        return wokenAt != Long.MIN_VALUE;
    }

    boolean waiting() {
        return descent.waiting();
    }

    boolean checkReach(ServerPlayer player, EntityMaid maid, long now, Vec3 eye, Vec3 anchor, double reach) {
        boolean flying = carrying && load >= .72 && (airTicks >= 3 || waiting()) && player.getAbilities().flying
                && !maid.onGround() && !maid.horizontalCollision && !maid.verticalCollision && !maid.isNoGravity();
        return descent.accept(now, previousEye, eye, anchor, reach, flying);
    }

    /**
     * 离地后开始记录转向。不同会话或不连续的游戏刻不能继承上一次甩动。
     */
    void sampleTurn(ServerPlayer player, EntityMaid maid, long now) {
        if (!carrying || waiting() || maid.onGround() || load < .72 || now != previousTurn + 1) {
            turns.clear();
            stroke.clear();
            swingTicks = 0;
            orbit.clear();
            tilt = 0;
            airTicks = 0;
        } else {
            accumulate(player, false);
            airTicks++;
            // 只在离地承重期间带动肩胯。尾巴从背面被抓住时保留背向，视线继续由原版独立控制。
            float facing = orbit.step(maid.getYRot(), player.getYRot());
            maid.setYRot(facing);
            maid.setYBodyRot(facing);
        }
        yaw = player.getYRot();
        pitch = player.getXRot();
        previousTurn = now;
    }

    private void accumulate(ServerPlayer player, boolean releasing) {
        turns.sample(player.getYRot() - yaw, releasing);
        double dy = pitch - player.getXRot();
        tilt = Mth.lerp(.57, tilt, Mth.clamp(dy, -20, 20));
        if (airTicks >= 2 && SLAM_ENABLED.get()) stroke.sample(-dy, SLAM_THRESHOLD.get(), releasing);
        else stroke.clear();
        if (Math.abs(turns.rate()) > 3.2 || Math.abs(Mth.wrapDegrees(player.getYRot() - yaw)) > 5) swingTicks = 4;
        else if (!releasing && swingTicks > 0) swingTicks--;
    }

    /**
     * 松手时把切向惯性引向玩家转到的方向。按实际落后距离修正出手角度，避免要转回头才能看到落点。
     */
    void release(ServerPlayer player, EntityMaid maid, ActiveForceSession session, long now, float turnLimit,
                 float continuousLimit) {
        if (!THROW_ENABLED.get() || !carrying || waiting() || load < .72 || airTicks < 2 || thrown || maid.onGround()
                || now < previousTurn || now - previousTurn > 1 || !ForceMovement.liftAllowed(maid)
                || ForceMovement.seatedOrSleeping(maid)) return;
        double delta = Mth.wrapDegrees(player.getYRot() - yaw);
        double interrupted = turns.interruptedRate(delta, now - session.lastInput, continuousLimit);
        if (Math.abs(delta) > .05f || Math.abs(player.getXRot() - pitch) > .05f)
            accumulate(player, true);
        double turn = turns.releaseRate();
        if (Math.abs(interrupted) > Math.abs(turn)) turn = interrupted;
        // 甩出依照实际转动半径，顶墙或收近后不会从未完成的外伸行程获得额外速度。
        double radius = player.position().subtract(maid.position()).horizontalDistance();
        double power = throwPower(turn, THROW_TURN.get(), turnLimit)
                * Mth.clamp(.81 + .105 * radius, .88, 1.14);
        double down = stroke.downwardSpeed();
        if (power < .025 && down <= 0) return;
        double angle = Math.toRadians(player.getYRot());
        Vec3 tangent = new Vec3(-Math.cos(angle), 0, -Math.sin(angle)).scale(Math.signum(turn));
        Vec3 outward = new Vec3(-Math.sin(angle), 0, Math.cos(angle));
        Vec3 aim = outward.add(tangent.scale(.42)).normalize();
        Vec3 offset = horizontal(maid.position().subtract(player.position()));
        Vec3 direction = aim.scale(5.3).add(outward.scale(2.3)).subtract(offset).normalize();
        Vec3 current = maid.getDeltaMovement();
        double cap = THROW_SPEED.get();
        Vec3 inherit = horizontal(current).scale(.34);
        Vec3 horizontal = limit(direction.scale(cap * power).add(inherit), cap);
        Vec3 flat = RootMotion.safeStep(maid, Vec3.ZERO, horizontal, cap, false);
        if (power < .025 || flat.horizontalDistanceSqr() < .0009 || flat.dot(direction) < .015) {
            if (down <= 0) return;
            flat = limit(inherit, cap);
        }
        // 移动后原版已经预扣下一刻重力，悬停时读取它会把正常出手压成向下扔。
        // 使用碰撞后真实的升降速度，向下甩仍能压低弧线，水平甩则补回近地滞空时间。
        double rise = .273 + .013 * tilt + .070 * player.getLookAngle().y;
        double vertical = Mth.clamp(session.rootVelocity.y + power * Mth.clamp(rise, .04, .32), -.36, .245);
        // 在首个快速下压帧松手也能向下甩出。水平转向上限不替代竖直速度。
        if (down > 0) vertical = Math.min(vertical, -down);
        Vec3 launch = flat.add(0, vertical, 0);
        if (!ActivePushPullTarget.finite(launch)) return;
        maid.setDeltaMovement(launch);
        maid.hasImpulse = true;
        session.measureMotion(launch);
        thrown = true;
    }

    /**
     * 原版移动只结算一次。支点上升时补偿玩家垂直速度，下降仍由重力落下并由张力兜住。
     */
    Vec3 velocity(EntityMaid maid, Vec3 vanilla) {
        // 超距等待只能消散已有的横向余速。保留原版重力，不能把目标瞬移到下降后的视点。
        if (waiting()) return vanilla.multiply(.23, 1., .23);
        double gravity = Math.max(0, maid.getAttributeValue(Attributes.GRAVITY)) * .98;
        double error = goalY - maid.getY();
        double up = Mth.clamp(motion.y, -.65, .90);
        double ascent = Math.max(0, up);
        double vertical = (vanilla.y + gravity) * .56 + .19 * error + .39 * up + .20 * climb * ascent;
        double tension = Mth.clamp(vertical - vanilla.y, 0, gravity + .105 + ascent * (.50 + .18 * climb)) * load;
        double y = Math.min(LIFT_SPEED.get() + Math.max(0, up), vanilla.y + tension);
        // 慢放仍由重力与张力控制。快速下砸只持续几刻，方块碰撞交给原版移动。
        if (slamming()) y = Math.min(y, -stroke.downwardSpeed());
        if (y > 0) y = Math.min(y, Math.max(0, ceiling - maid.getY()));
        Vec3 lateral = carryVelocity(vanilla, motion, swing.scale(load), lead, SWING_SPEED.get());
        return lateral.add(0, y, 0);
    }

    boolean slamming() {
        return carrying && !waiting() && stroke.downwardSpeed() > 0;
    }

    boolean swinging() {
        return carrying && !waiting() && swingTicks > 0;
    }

    double horizontalLimit() {
        return SWING_SPEED.get() + motion.horizontalDistance();
    }
}
