package com.github.JumDa5he.moreanimation.collision;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** 服务端受力和客户端鼠标投影共用世界坐标、格和游戏刻。 */
public final class SustainedForceMath {
    private SustainedForceMath() {}

    /** 转向包先更新玩家朝向，服务端头部偏航到下一刻才跟进。与本地玩家射线保持相同的乘骑分支。 */
    static Vec3 aim(Player player) {
        return (player.isPassenger() ? player.getViewVector(1) : player.getLookAngle()).normalize();
    }

    /** 将渲染视点约束在最近一次实际移动内。传送或不连续的坐标不用于插值。 */
    public static Vec3 pressEye(Vec3 previous, Vec3 current, Vec3 hint) {
        Vec3 step = previous.subtract(current);
        double d = step.lengthSqr();
        if (!(d > 1.e-6 && d <= 1.35 * 1.35)) return current;
        double t = step.dot(hint.subtract(current)) / d;
        return Double.isFinite(t) ? current.add(step.scale(Mth.clamp(t, 0, 1))) : current;
    }

    /** 飞行中只有实际升高落后且抓点逼近绳长上限时才内收。低部位上提后自然解除。 */
    public static double climbAssist(double distance, double reach, double verticalLag) {
        return smooth(.36, 1.05, verticalLag) * smooth(reach - 1.08, reach - .32, distance);
    }

    /** 快速下降时，几次移动可能在女仆只走了一步的时间内一起到达。只记住已承重的这一次下降。 */
    public static final class FlightDescent {
        private long start = Long.MIN_VALUE;
        private boolean waiting;

        public boolean waiting() { return waiting; }

        public void clear() {
            start = Long.MIN_VALUE;
            waiting = false;
        }

        /** 实体碰撞箱仍须在射程内。抓点短暂落后时最多等五刻，期间不接受施力或甩出。 */
        public boolean accept(long now, Vec3 previous, Vec3 eye, Vec3 anchor, double reach, boolean airborne) {
            double distance = eye.distanceToSqr(anchor);
            boolean inside = distance <= reach * reach;
            if (!airborne || previous == null) {
                clear();
                return inside;
            }
            double drop = previous.y - eye.y;
            if (drop > .85 && drop <= 3.6
                    && eye.subtract(previous).horizontalDistanceSqr() <= 1.8 * 1.8
                    && previous.distanceToSqr(anchor) <= reach * reach
                    && (start == Long.MIN_VALUE || now - start > 12)) start = now;
            // 只有刚下降时就越界，或随后又下落了一刻，才进入等待。连续移动不能续期。
            double max = reach + Math.min(1., reach * .23);
            waiting = !inside && start != Long.MIN_VALUE && now >= start && now - start < (waiting ? 5 : 2)
                    && anchor.y > eye.y + 1.2 && distance <= max * max;
            return inside || waiting;
        }
    }

    /** 每刻一次的视角采样。松手包可能同时带来上一刻尚未处理的旋转和本帧的旋转。 */
    public static double turnRate(double previous, double degrees, boolean releasing) {
        if (!Double.isFinite(previous) || !Double.isFinite(degrees)) return 0;
        double delta = Mth.wrapDegrees(degrees);
        if (releasing && previous * delta > 0) {
            // 同向匀速时扣除至多一刻的重复增量。保留突然加速的超出量，反向甩动独立处理。
            double speed = Math.abs(previous);
            double overlap = Mth.clamp(Math.abs(delta) - speed, 0, speed);
            delta -= Math.copySign(overlap, delta);
        }
        double response = Math.abs(delta) < .25 ? .62 : previous * delta < 0 ? .78 : .56;
        return Mth.lerp(response, previous, Mth.clamp(delta, -32, 32));
    }

    /** 脱手只记最近的有效甩动。短暂回正不会立刻吞掉惯性，明确反向时改用新方向。 */
    public static final class TurnWindow {
        private double filtered, peak, lastStep, priorStep;
        private double beforePause;
        private int age, stillTicks;

        public void clear() {
            filtered = peak = lastStep = priorStep = beforePause = 0;
            age = stillTicks = 0;
        }

        public void sample(double degrees, boolean releasing) {
            double delta = Mth.wrapDegrees(degrees);
            // 只记停顿前服务端连续看见的同向转动。跟随、摆动和正常停手仍按每刻真实时间衰减。
            if (!releasing && Math.abs(delta) < .01) {
                if (stillTicks == 0) {
                    beforePause = lastStep * priorStep > 0 && lastStep * filtered > 0
                            && Math.min(Math.abs(lastStep), Math.abs(priorStep)) >= 1 ? filtered : 0;
                }
                stillTicks = Math.min(10, stillTicks + 1);
            } else {
                stillTicks = 0;
                beforePause = 0;
            }
            // 帧率稍低时，最后一次上报可能跨过三个逻辑刻。仅在前两次几乎匀速且正好同向叠加时
            // 补算其中一刻。突然加速、反向甩动和单帧轻弹继续按真实增量处理。
            if (releasing && Math.abs(lastStep) >= 1 && Math.abs(lastStep - priorStep) <= .15
                    && Math.abs(delta - lastStep * 3) <= .24) {
                filtered = turnRate(filtered, lastStep, false);
                delta -= lastStep;
            }
            priorStep = lastStep;
            lastStep = delta;
            filtered = turnRate(filtered, delta, releasing);
            if (peak * delta < 0 && Math.abs(delta) >= 8 && filtered * delta > 0) {
                peak = 0;
            }
            if (!releasing) age++;
            if (age > 3 || Math.abs(filtered) > Math.abs(peak) * (age > 1 ? .86 : 1)) {
                peak = filtered;
                age = 0;
            }
        }

        public double rate() { return filtered; }

        /** 松手前短暂无包才可接续。期间收到抓点更新说明玩家确实停了，不能延长惯性。 */
        public double interruptedRate(double lastTurn, long sinceInput, float continuousLimit) {
            if (stillTicks < 2 || stillTicks > 9 || sinceInput < stillTicks || !Float.isFinite(continuousLimit)
                    || continuousLimit <= 0 || !Double.isFinite(lastTurn)) return 0;
            double delta = Mth.wrapDegrees(lastTurn);
            if (beforePause * delta < 0 && Math.abs(delta) >= 8) return 0;
            return Math.copySign(Math.min(Math.abs(beforePause), continuousLimit), beforePause);
        }

        public double releaseRate() {
            double remembered = peak * switch (age) {
                case 0, 1 -> 1.;
                case 2 -> .94;
                case 3 -> .78;
                default -> 0.;
            };
            return Math.abs(remembered) > Math.abs(filtered) ? remembered : filtered;
        }
    }

    /** 本地只给出近四刻的转速上界，防止多次转向一起到达时被误当成一次猛甩。 */
    public static final class TurnLimit {
        private final float[] recent = new float[4];
        private int count, next, ticks;
        private float previous, partial, interval;
        private boolean active;

        public void clear() {
            active = false;
            count = next = ticks = 0;
            partial = interval = 0;
        }

        /** 低帧率时一帧可能经过数个逻辑刻，鼠标却只更新一次。 */
        public void rendered(float time) {
            if (!active || !Float.isFinite(time)) return;
            // 帧间隔可能跨过非整数刻。一刻内渲染多帧时也要累计到下次读取视角为止。
            interval = Mth.clamp(interval + ticks + time - partial, 0, 4);
            partial = time;
            ticks = 0;
        }

        public void tick(float yaw) {
            if (!Float.isFinite(yaw)) {
                clear();
                return;
            }
            if (active) {
                float delta = Mth.wrapDegrees(yaw - previous);
                // 同帧内若还有独立输入，每次按一刻计，不重复分摊同一帧的时长。
                recent[next] = delta / Math.max(1, interval);
                next = (next + 1) % recent.length;
                count = Math.min(count + 1, recent.length);
            }
            previous = yaw;
            active = true;
            interval = 0;
            ++ticks;
        }

        public float finish(float yaw) {
            if (!Float.isFinite(yaw)) return 0;
            if (active && Math.abs(Mth.wrapDegrees(yaw - previous)) > .01f) tick(yaw);
            // 刚收到离地确认时还没有完整取样，交给服务端原有的起甩判定。
            if (count < 2) return 32;
            float limit = 0;
            for (int i = 0; i < count; ++i) limit = Math.max(limit, Math.abs(recent[i]));
            return Math.min(limit, 32);
        }

        /** 仅用相邻同向两次中较慢的速度限制断续输入。停稳后单独一甩不能带回上次转动。 */
        public float continuousLimit() {
            float limit = 0;
            for (int i = 1; i < count; ++i) {
                int index = (next + recent.length - i) % recent.length;
                float a = recent[index], b = recent[(index + recent.length - 1) % recent.length];
                if (a * b > 0) limit = Math.max(limit, Math.min(Math.abs(a), Math.abs(b)));
            }
            return Math.min(limit, 32);
        }
    }

    /** 绷紧后以原来的抓取面为基准跟转。忽略实体自身朝向的微小变化，避免 AI 回头时重复累积。 */
    public static final class BodyOrbit {
        private double last, heading, angle, velocity;
        private boolean ready;

        public void clear() { ready = false; }

        public float step(float body, float view) {
            if (!Float.isFinite(body) || !Float.isFinite(view)) {
                clear();
                return Float.isFinite(body) ? body : 0;
            }
            if (!ready) {
                last = view;
                heading = angle = body;
                velocity = 0;
                ready = true;
                return body;
            }
            double change = Mth.wrapDegrees(view - last);
            last = view;
            heading = Mth.wrapDegrees(heading + change);
            double error = Mth.wrapDegrees(heading - angle);
            if (Math.abs(error) > 164 && Math.abs(change) > 1) error = Math.copySign(Math.abs(error), change);
            // 以骨盆的转动惯量吸收短促抖动。急停允许小幅回摆，但不保留整圈的欠转量。
            double wanted = .49 * velocity + .145 * error + .20 * Mth.clamp(change, -15, 15);
            velocity = Mth.clamp(velocity + Mth.clamp(wanted - velocity, -4.1, 4.1), -16, 16);
            angle = Mth.wrapDegrees(angle + velocity);
            return (float)angle;
        }
    }

    public static double throwPower(double rate, double threshold) {
        if (!Double.isFinite(rate) || !Double.isFinite(threshold)) return 0;
        double excess = Math.abs(rate) - threshold;
        return smooth(0, 1.25, excess) * (.35 + .65 * smooth(0, 5.2, excess));
    }

    /** 客户端的采样只允许削减合包造成的额外力度，不能自行添加动量或选择出手方向。 */
    public static double throwPower(double rate, double threshold, float limit) {
        if (!Double.isFinite(rate) || !Float.isFinite(limit) || limit <= 0) return 0;
        return throwPower(Math.min(Math.abs(rate), limit), threshold);
    }

    /** 在随玩家平移的水平面上追赶当前朝向。大角度掉头先沿圆弧绕行，避免走直线撞到持有者。 */
    public static Vec3 carryError(Vec3 relative, Vec3 target, double turn) {
        double radius = relative.horizontalDistance();
        double distance = target.horizontalDistance();
        if (radius < .12 || distance < .12) return horizontalDelta(target, relative);
        double cross = relative.x * target.z - relative.z * target.x;
        double dot = relative.x * target.x + relative.z * target.z;
        double arc = Math.atan2(cross, dot);
        if (Math.abs(arc) < .84) return horizontalDelta(target, relative);
        if (Math.abs(arc) > 2.85 && Math.abs(turn) > 1) arc = turn;
        double a = Math.copySign(.84, arc), c = Math.cos(a), s = Math.sin(a);
        double r = Math.max(distance, Math.min(radius, distance * 1.20)) / radius;
        return new Vec3((relative.x*c-relative.z*s)*r-relative.x, 0, (relative.x*s+relative.z*c)*r-relative.z);
    }

    /** 速度前馈跟住正在转动的视角，位置误差负责最后归位。限加速度可避免镜头急停时身体抽动。 */
    public static Vec3 carryVelocity(Vec3 velocity, Vec3 motion, Vec3 error, Vec3 lead, double speed) {
        double vx = velocity.x - motion.x, vz = velocity.z - motion.z;
        double leadSpeed = lead.horizontalDistance();
        double turning = smooth(.018, .16, leadSpeed);
        // 横摆时加重位置误差的比重，少继承上一刻的切向速度，减轻频繁换向时的过冲。
        double damping = .235 - .085 * turning;
        double gain = .37 + .23 * turning;
        Vec3 wanted = limited(vx * damping + error.x * gain + lead.x * .858,
                error.y * gain + lead.y * .858, vz * damping + error.z * gain + lead.z * .858, speed);
        // 急转时可较快靠近速度上限，小幅往返和正常转身仍用柔和的起停速度。
        double rapid = smooth(.44, .65, Math.max(leadSpeed, Math.sqrt(vx * vx + vz * vz)));
        double moving = motion.horizontalDistance();
        double change = Math.min(speed * (.52 + .17 * rapid), .265 + .16 * rapid) + Math.min(.28, moving * .64);
        Vec3 next = approach(horizontal(velocity), wanted.add(motion.x, 0, motion.z), change);
        return limit(next, speed + moving);
    }

    /** 收紧骨链仍用原行程。承重后只放缓视角产生的升幅，让抓点尽量留在画面内。 */
    public static double liftTravel(HitRegion region, double requested, double takeUp, double height) {
        double free = requested - takeUp;
        if (free <= 0) return requested;
        double scale = switch (region.support()) {
            case EAR -> .94;
            case HEAD -> .78;
            case CHEST, WAIST -> .65;
            case LEG -> .65 - .055 * region.segment();
            case ARM, TAIL -> .52;
        };
        // 继续大幅抬头仍能到达配置上限。飞行和跳跃的真实高度在外面单独相加。
        double gain = Mth.lerp(smooth(1.64, 3.7, free), scale, .85);
        return takeUp + Math.min(height, free * gain);
    }

    /** 支点只纠正有限的横向偏心。约束剩余的径向距离，避免长尾和大模型把实体拉到玩家身上。 */
    public static Vec3 gripBias(Vec3 measured, Vec3 forward, Vec3 right, double radius) {
        double across = Mth.clamp(measured.dot(right), -.50, .50);
        double depth = Mth.clamp(measured.dot(forward), -.28, Mth.clamp(radius - 2.04, 0, .32));
        return combine(right, across, forward, depth);
    }

    /** 固定在按下瞬间的屏幕坐标系，垂直观察时也保留屏幕右方向。 */
    record View(Vec3 eye, Vec3 forward, Vec3 right, Vec3 up) {
        static View capture(Player player) {
            double yaw = Math.toRadians(player.isPassenger()?player.getViewYRot(1):player.getYRot());
            Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
            Vec3 forward = aim(player);
            return new View(player.getEyePosition(), forward, right, right.cross(forward).normalize());
        }

        Vec3 dragAngles(Vec3 look, Vec3 previous) {
            double ahead = look.dot(forward);
            if (!Double.isFinite(ahead) || ahead < .04) return previous;
            double x = look.dot(right), y = look.dot(up);
            double transverse = Math.hypot(x, y);
            if (!Double.isFinite(transverse)) return previous;
            if (transverse < 1.e-7) return Vec3.ZERO;
            double angle = Math.max(0, Math.toDegrees(Math.atan2(transverse, ahead)) - .18);
            return combine(right, x, up, y).scale(Math.min(angle, 40) / transverse);
        }
    }

    public static Vec3 limit(Vec3 vector, double length) {
        double squared = vector.lengthSqr();
        if (!Double.isFinite(squared) || !(length > 0)) return Vec3.ZERO;
        return squared > length * length ? vector.scale(length / Math.sqrt(squared)) : vector;
    }

    /** 保持分量运算次序，只为最终结果构造向量。 */
    static Vec3 combine(Vec3 a, double weightA, Vec3 b, double weightB) {
        return new Vec3(a.x * weightA + b.x * weightB, a.y * weightA + b.y * weightB, a.z * weightA + b.z * weightB);
    }

    public static Vec3 limited(double x, double y, double z, double length) {
        double squared = x * x + y * y + z * z;
        if (!Double.isFinite(squared) || !(length > 0) || squared == 0) return Vec3.ZERO;
        if (squared <= length * length) return new Vec3(x, y, z);
        double scale = length / Math.sqrt(squared);
        return new Vec3(x * scale, y * scale, z * scale);
    }

    public static Vec3 approach(Vec3 old, Vec3 next, double speed) {
        return advance(old, next.x - old.x, next.y - old.y, next.z - old.z, speed);
    }

    /** 保留先插值再限速的顺序，不分配中间位置。 */
    public static Vec3 approach(Vec3 old, Vec3 next, double blend, double speed) {
        return advance(old, Mth.lerp(blend, old.x, next.x) - old.x,
                Mth.lerp(blend, old.y, next.y) - old.y, Mth.lerp(blend, old.z, next.z) - old.z, speed);
    }

    private static Vec3 advance(Vec3 old, double x, double y, double z, double speed) {
        double squared = x * x + y * y + z * z;
        if (!(speed > 0) || !Double.isFinite(squared) || squared == 0) return old;
        double scale = squared > speed * speed ? speed / Math.sqrt(squared) : 1;
        return old.add(x * scale, y * scale, z * scale);
    }

    public static double smooth(double low, double high, double value) {
        double t = Mth.clamp((value - low) / (high - low), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** 耳尾从命中处开始弯曲，局部位移或持续的弹性张力越过门槛，才让上级逐渐接力。 */
    static double transmission(HitRegion region, int zone, double age, double bend, double tension) {
        if (!region.appendage()) return 1;
        double threshold = region.ear() ? .50 + .075 * zone : .12 + .17 * zone;
        double delay = region.ear() ? 3 + zone : 1 + 1.5 * zone;
        double load = Math.max(bend, tension * smooth(3, 14, age));
        return smooth(delay, delay + 5, age) * smooth(threshold, 1, load) * region.transmission(zone);
    }

    /** 视线擦过平面、交点在眼后或计算失效时，沿用上一次有效目标。 */
    public static Vec3 project(Vec3 eye, Vec3 look, Vec3 origin, Vec3 normal, Vec3 previous, double radius) {
        double denominator = look.dot(normal);
        if (denominator < .075 || !Double.isFinite(denominator)) return previous;
        double distance = origin.subtract(eye).dot(normal) / denominator;
        if (!Double.isFinite(distance) || distance < 0) return previous;
        return origin.add(limit(eye.add(look.scale(distance)).subtract(origin), radius));
    }

    public static double radius(HitRegion region, double max) {
        return max * switch (region) {
            case HEAD -> .38;
            case EAR_LEFT, EAR_RIGHT -> .26;
            case TAIL -> .85;
            case CHEST -> .65;
            case WAIST -> .74;
            default -> switch (region.segment()) {
                case 0 -> .55;
                case 1 -> .77;
                default -> 1;
            };
        };
    }

    /** 检查脚下当前碰撞箱与实际方块形状，不以即将落脚的位置限制水平运动。 */
    public static boolean supported(Entity entity) {
        return entity.onGround() && BlockSupport.below(entity, entity.getBoundingBox(), .025);
    }

    static Vec3 horizontal(Vec3 v) { return v.y == 0 ? v : new Vec3(v.x, 0, v.z); }

    /** 直接投影玩家相对位移，前后移动不改变施力轴。 */
    static double projection(Vec3 end, Vec3 start, Vec3 axis) {
        return (end.x - start.x) * axis.x + (end.y - start.y) * axis.y + (end.z - start.z) * axis.z;
    }

    static Vec3 horizontalDelta(Vec3 a, Vec3 b) { return new Vec3(a.x - b.x, 0, a.z - b.z); }

    static Vec3 rotatedOffset(Vec3 origin, Vec3 local, double c, double s) {
        return origin.add(c * local.x - s * local.z, local.y, s * local.x + c * local.z);
    }

    static Vec3 rotate(Vec3 vector, double degrees) {
        double angle = Math.toRadians(degrees);
        double c = Math.cos(angle), s = Math.sin(angle);
        return new Vec3(c*vector.x - s*vector.z, vector.y, s*vector.x + c*vector.z);
    }

    static Vec3 steer(Vec3 old, Vec3 next) {
        if (next.horizontalDistanceSqr() < 1.e-6) return old;
        double angle = Math.toDegrees(Math.atan2(next.z, next.x) - Math.atan2(old.z, old.x));
        return rotate(old, Mth.clamp(Mth.wrapDegrees(angle), -12., 12.));
    }
}
