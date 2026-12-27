package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.CollisionContactDebugPacket;
import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.collision.ForceSessionFrame;
import com.github.JumDa5he.moreanimation.collision.ForceSource;
import com.github.JumDa5he.moreanimation.collision.GripImpactMotion;
import com.github.JumDa5he.moreanimation.collision.GripReach;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.SustainedForceMath;
import com.github.JumDa5he.moreanimation.compat.network.ActivePushPullRequestPacket;
import com.github.JumDa5he.moreanimation.compat.network.ExpressionSyncPacket;
import com.github.JumDa5he.moreanimation.compat.network.ForceSessionBeginPacket;
import com.github.JumDa5he.moreanimation.compat.network.ForceSessionEndPacket;
import com.github.JumDa5he.moreanimation.compat.network.ForceSessionSyncPacket;
import com.github.JumDa5he.moreanimation.compat.network.ForceSessionUpdatePacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingContactPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * 独立回归检查。使用项目的主编译类路径，测试类不进入发布包。
 */
public final class VerticalGripCheck {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static int packetChecks;

    private static <T> void roundTrip(T packet, StreamCodec<FriendlyByteBuf, T> codec) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            codec.encode(buf, packet);
            check(packet.equals(codec.decode(buf)), "会话编解码不一致 " + packet);
            check(buf.readableBytes() == 0, "会话包有未读取的字段");
            packetChecks++;
        } finally {
            buf.release();
        }
    }

    private static void packets() {
        var source = new UUID(123, 456);
        var target = new UUID(111, 333);
        var session = new UUID(678, 900);
        var dimension = ResourceLocation.tryParse("minecraft:overworld");
        // 正负世界边界附近的非整数位置可发现把绝对坐标压成单精度造成的漂移。
        var root = new Vec3(29999940.03125, 211.8125, -29999940.125);
        var point = new Vec3(-.125, 1.5, .0625);
        var velocity = new Vec3(.75, .125, -.5);
        var span = new ActivePushPullTarget.Span(point, .875f);
        for (var region : HitRegion.values()) {
            var expected = region.ear() ? HitRegion.Support.EAR : region.arm() ? HitRegion.Support.ARM :
                    region.leg() ? HitRegion.Support.LEG : HitRegion.Support.valueOf(region.name());
            check(region.loadBearing() && region.support() == expected, "错误的承重路径 " + region);
            String bone = switch (region) {
                case EAR_LEFT -> "Left_ear";
                case EAR_RIGHT -> "Right_ear";
                case TAIL -> "Tail14";
                default -> "";
            };
            var claim = new ActivePushPullTarget.Claim(region, region.appendage() ? 2 : 0,
                    point, velocity, Vec3.ZERO, 65538, -8712, 2.25, bone);
            var request = new ActivePushPullRequestPacket(193, target, true, 134215, claim);
            roundTrip(request, ActivePushPullRequestPacket.STREAM_CODEC);
            var contact = new CollisionImpactPacket.ManualContact(ForceSource.MANUAL_PULL, source, root,
                    region, bone, root.add(point), velocity, 8195, .375f, region.appendage() ? 2 : 0);
            roundTrip(new CollisionImpactPacket(193, target, dimension, 8195, 65538, .5f, .25f, .5f,
                            .25f, .125f, .75f, -90, contact, CollisionImpactPacket.Grade.SPRINT, root, .25f),
                    CollisionImpactPacket.STREAM_CODEC);
            for (boolean capture : new boolean[]{true, false}) {
                var init = new ForceSessionBeginPacket(capture, request, capture ? ActivePushPullTarget.Span.NONE : span);
                roundTrip(init, ForceSessionBeginPacket.STREAM_CODEC);
            }
            for (boolean end : new boolean[]{false, true}) {
                var traction = new ForceSessionFrame.Traction(.625f, 1, .9375f, velocity, true, end);
                var frame = new ForceSessionFrame(session, source, 193, target, 134215, 8195, 8065, true, end, region,
                        claim.boneId(), bone, claim.modelStamp(), point, root.subtract(point), root.add(point), root.add(velocity),
                        point, velocity, point, 12.5, .375, 32, velocity, point, root, velocity, 2.25, false, true, traction);
                roundTrip(new ForceSessionSyncPacket(dimension, frame), ForceSessionSyncPacket.STREAM_CODEC);
            }
        }
        roundTrip(new CollisionContactDebugPacket(dimension, 193, 8195, "墙面接触", "速度", "法线"),
                CollisionContactDebugPacket.STREAM_CODEC);
        roundTrip(new ExpressionSyncPacket(new MaidRef(193, target, dimension), "dizziness", "LIFT", 8195, 40),
                ExpressionSyncPacket.STREAM_CODEC);
        for (boolean active : new boolean[]{true, false}) {
            roundTrip(new GroomingContactPacket(session, 7, 18, 2, 1, 8, active,
                    .125f, .75f, .5f, 1.25f, -.25f), GroomingContactPacket.STREAM_CODEC);
        }
        check(new ForceSessionUpdatePacket(session, 4, point).reachSteps() == 0, "旧输入应使用默认距离");
        for (var end : new ForceSessionEndPacket[]{new ForceSessionEndPacket(session, 0, true),
                new ForceSessionEndPacket(session, 0, true, 5.75f),
                new ForceSessionEndPacket(session, 0, true, 6.125f, 5.75f),
                new ForceSessionEndPacket(session), new ForceSessionEndPacket(134215)}) {
            roundTrip(end, ForceSessionEndPacket.STREAM_CODEC);
        }
    }

    private record Joint(String name, String parent, float x, float y, float z,
                         boolean hasMesh, PalmGeometry palm) implements PalmGeometry.Joint {
    }

    private static void wrist() {
        var shoulder = new Joint("LeftArm", "", 0, 10, 0, true, null);
        var fore = new Joint("LeftForeArm", "LeftArm", 0, 8, 0, true, null);
        var hand = new Joint("LeftHand", "LeftForeArm", 1, -2, 0, false, null);
        var grip = new Joint("LeftHandLocator", "LeftHand", 0, 6, 0, false, null);
        var joints = new java.util.HashMap<>(Map.of(shoulder.name, shoulder, fore.name, fore, hand.name, hand, grip.name, grip));
        var bound = PalmGeometry.distal(joints, "Left", shoulder, fore);
        check(bound != null && bound.bone() == fore && bound.point().y() == 6, "远端空骨覆盖了前臂掌点");
        var mesh = new Joint("cuff", "LeftForeArm", 0, 6, 0, true, new PalmGeometry(0, 5.9f, 0, .55f));
        joints.put(mesh.name, mesh);
        check(PalmGeometry.distal(joints, "Left", shoulder, fore).point() == mesh.palm, "漏掉腕旁的实际掌块");
        joints.put(grip.name, new Joint(grip.name, "RightForeArm", 0, 6, 0, false, null));
        check(PalmGeometry.distal(joints, "Left", shoulder, fore) == null, "误用对侧腕部");
    }

    private static void joints() {
        var ik = new TwoBoneStepIk();
        var rng = new Random(20261214);
        var hip = new Vector3f(.25f, .5f, -.25f);
        check(!ik.solve(hip, hip, .3f, .3f, hip), "重合目标不能提供方向");
        check(!ik.solve(hip, new Vector3f(Float.NaN), .3f, .3f, hip), "非有限目标应被拒绝");
        for (int i = 0; i < 20000; i++) {
            float a = .04f + rng.nextFloat() * .8f;
            float b = i % 5 == 0 ? a : .04f + rng.nextFloat() * .8f;
            var d = new Vector3f(rng.nextFloat() - .5f, rng.nextFloat() - .5f, rng.nextFloat() - .5f).normalize();
            float reach = switch (i % 4) {
                case 0 -> .0005f;
                case 1 -> a + b;
                case 2 -> 5 * (a + b);
                default -> rng.nextFloat() * (a + b) + .001f;
            };
            var pole = i % 3 == 0 ? d : new Vector3f(0, 0, 1);
            check(ik.solve(hip, new Vector3f(hip).fma(reach, d), a, b, pole), "两段求解失败 " + i);
            check(Math.abs(ik.knee.distance(hip) - a) < .00002f, "近段长度漂移 " + i);
            check(Math.abs(ik.knee.distance(ik.ankle) - b) < .00002f, "远段长度漂移 " + i);
        }
    }

    /**
     * 对照八角点的最低高度，覆盖侧躺、倒置、非等比缩放和镜像鞋面。
     */
    private static void shoeContact() {
        var rng = new Random(1110);
        var shoe = new FootGeometry(-1.8f, -1.2f, -3, 2.2f, 1.4f, 2.5f);
        var matrix = new org.joml.Matrix4f();
        var point = new Vector3f();
        for (int i = 0; i < 3000; ++i) {
            matrix.translation(rng.nextFloat(), rng.nextFloat(), rng.nextFloat())
                    .rotateXYZ(6.28f * rng.nextFloat(), 6.28f * rng.nextFloat(), 6.28f * rng.nextFloat())
                    .scale(rng.nextFloat() * 2, rng.nextFloat() * 4 - 2, rng.nextFloat() * 2);
            matrix.transformPosition(point.set(shoe.x(), shoe.y0(), shoe.z()).div(16));
            float lowest = CollisionLegRig.shoeBottom(shoe, matrix, point.y);
            float expected = Float.POSITIVE_INFINITY;
            for (int bits = 0; bits < 8; ++bits) {
                point.set((bits & 1) == 0 ? shoe.x0() : shoe.x1(), (bits & 2) == 0 ? shoe.y0() : shoe.y1(),
                        (bits & 4) == 0 ? shoe.z0() : shoe.z1()).div(16);
                expected = Math.min(expected, matrix.transformPosition(point).y);
            }
            check(Math.abs(lowest - expected) < 2.e-5f, "鞋面朝向与床面接触高度不符 " + i);
        }
    }

    private static void release() {
        for (int side : new int[]{-1, 1}) {
            double slow = 0, fast = 0;
            for (int tick = 0; tick < 4; tick++) {
                slow = SustainedForceMath.turnRate(slow, 4 * side, false);
                fast = SustainedForceMath.turnRate(fast, 12 * side, false);
            }
            check(Math.abs(SustainedForceMath.turnRate(slow, 8 * side, true)) < 4.5, "慢转合包误判甩出");
            check(Math.abs(SustainedForceMath.turnRate(slow, -352 * side, true)) < 4.5, "跨越偏航边界误判甩出");
            check(SustainedForceMath.turnRate(fast, -336 * side, true) * side > 11, "跨边界丢失转向");
            check(SustainedForceMath.turnRate(0, 26 * side, true) * side > 13, "漏掉最后一帧的快速甩动");
            check(SustainedForceMath.turnRate(fast, -20 * side, true) * side < -10, "反向甩动方向错误");
            for (int tick = 0; tick < 4; tick++) fast = SustainedForceMath.turnRate(fast, 0, false);
            check(Math.abs(fast) < .5, "停稳仍积存角速度");
        }
    }

    private static void inertia() {
        var oldEye = new Vec3(0, 1.62, 0);
        var eye = oldEye.add(.09, .42, 0);
        var mid = oldEye.lerp(eye, .25);
        check(SustainedForceMath.pressEye(oldEye, eye, mid.add(0, 0, 1)).distanceTo(mid) < 1e-6, "跳跃取样偏离实际轨迹");
        check(SustainedForceMath.pressEye(oldEye, eye, Vec3.ZERO).distanceTo(oldEye) < 1e-6, "视点超出上一刻");
        check(SustainedForceMath.pressEye(Vec3.ZERO, eye, mid).equals(eye), "传送后沿用了旧视点");
        check(SustainedForceMath.climbAssist(4.36, 4.5, 1.36) == 1, "飞行中低抓点没有及时内收");
        check(SustainedForceMath.climbAssist(4.36, 4.5, .1) == 0, "已追上玩家高度时不应内收");
        check(SustainedForceMath.climbAssist(2.8, 4.5, 1.36) == 0, "正常飞行距离不应内收");
        check(SustainedForceMath.climbAssist(4.36, 6, 1.36) == 0, "未采用自定义会话距离");
        var window = new SustainedForceMath.TurnWindow();
        for (int side : new int[]{-1, 1}) {
            window.clear();
            for (int tick = 0; tick < 6; tick++) window.sample(4 * side, false);
            window.sample(-352 * side, true);
            check(SustainedForceMath.throwPower(window.releaseRate(), 4.5) == 0, "慢转松手不应甩出");
            window.clear();
            window.sample(4 * side, false);
            window.sample(4 * side, false);
            window.sample(12 * side, true);
            check(SustainedForceMath.throwPower(window.releaseRate(), 4.5) == 0, "跨三刻匀速松手误甩");
            window.clear();
            window.sample(6 * side, false);
            window.sample(6 * side, false);
            window.sample(18 * side, true);
            check(Math.abs(window.releaseRate() * side - 6) < .15, "跨三刻匀速松手力度突变");
            window.clear();
            window.sample(3 * side, false);
            window.sample(4 * side, false);
            window.sample(18 * side, true);
            check(window.releaseRate() * side > 8, "真正加速时不应扣除额外行程");
            window.clear();
            for (int tick = 0; tick < 5; tick++) window.sample(6 * side, false);
            check(SustainedForceMath.throwPower(window.releaseRate(), 4.5) > .35, "中速转动应能甩出");
            window.sample(12 * side, false);
            window.sample(12 * side, false);
            window.sample(-4 * side, true);
            check(window.releaseRate() * side > 8, "回正少许不应抹掉动量");
            for (int tick = 0; tick < 3; tick++) window.sample(0, false);
            check(window.releaseRate() * side > 5, "短暂延迟后应保留惯性");
            window.sample(0, false);
            check(SustainedForceMath.throwPower(window.releaseRate(), 4.5) == 0, "停稳不应甩出");
            window.sample(13 * side, true);
            check(window.releaseRate() * side > 6, "松手同刻的短甩未识别");
            window.sample(-18 * side, true);
            check(window.releaseRate() * side < -9, "明确反向时应改用反向速度");
            window.clear();
            check(window.releaseRate() == 0 && window.rate() == 0, "新会话残留甩动");
            Vec3 start = new Vec3(0, 0, 2.4), end = start.scale(-1);
            Vec3 step = SustainedForceMath.carryError(start, end, side * 10);
            check(step.x * side < -1 && start.add(step).length() > 2, "掉头时应从转动一侧绕过持有者");
            Vec3 at = start, prior = Vec3.ZERO;
            for (int tick = 1; tick <= 32; ++tick) {
                Vec3 target = start.yRot((float) (-side * Math.toRadians(9 * Math.min(tick, 20))));
                Vec3 last = start.yRot((float) (-side * Math.toRadians(9 * Math.min(tick - 1, 20))));
                Vec3 error = SustainedForceMath.carryError(at, target, 9 * side);
                Vec3 next = SustainedForceMath.carryVelocity(prior, Vec3.ZERO, error, target.subtract(last), .58);
                check(next.length() <= .58001 && next.distanceTo(prior) <= .26501 && next.y == 0, "水平跟随超限");
                at = at.add(next);
                check(at.length() > 1.7 && at.length() < 3.1, "转向时失去悬挂半径");
                prior = next.scale(.91);
            }
            check(at.distanceTo(end) < .025 && prior.length() < .015, "掉头停稳后未及时归位");
        }
        check(SustainedForceMath.throwPower(Double.NaN, 4.5) == 0, "非数转向不能甩出");
        check(SustainedForceMath.throwPower(200, 4.5) == 1, "甩出速度未封顶");
    }

    /**
     * 低帧率下既可能每刻都有输入，也可能整帧只读到一次新角度。两种到达节奏都要保留。
     */
    private static void releaseLimit() {
        var samples = new SustainedForceMath.TurnLimit();
        for (int side : new int[]{1, -1}) {
            for (int frame : new int[]{1, 2, 3, 4})
                for (boolean merged : new boolean[]{false, true}) {
                    for (int rate : new int[]{4, 6, 10}) {
                        samples.clear();
                        float yaw = 178 * side;
                        samples.tick(yaw);
                        samples.rendered(0);
                        for (int i = 1; i <= 16; i++) {
                            if (!merged || (i - 1) % frame == 0)
                                yaw = net.minecraft.util.Mth.wrapDegrees(yaw + side * rate * (merged ? frame : 1));
                            samples.tick(yaw);
                            if (i % frame == 0) samples.rendered(0);
                        }
                        float limit = samples.finish(yaw);
                        check(Math.abs(limit - rate) < .001, "相同角速度在不同帧率下得到不同上界");
                        check(SustainedForceMath.throwPower(24 * side, 4.5, limit)
                                == SustainedForceMath.throwPower(rate, 4.5), "合包放大甩出");
                        for (int i = 0; i < 4; ++i) samples.tick(yaw);
                        check(samples.finish(yaw) == 0, "静止后保留旧转速");
                    }
                }
            samples.clear();
            samples.tick(0);
            samples.tick(0);
            samples.tick(0);
            check(samples.finish(13 * side) == 13, "松手当帧的短甩被过滤");
            samples.clear();
            samples.tick(0);
            samples.tick(10 * side);
            samples.tick(20 * side);
            check(samples.finish(16 * side) == 10, "轻微回正削掉整次转向");
        }
        // 首尾两帧间只有两个整刻，但加上帧内进度共经过 2.86 刻，不能把 4 度误读成 5.72 度。
        samples.clear();
        samples.tick(0);
        samples.rendered(.02f);
        samples.tick(0);
        samples.tick(0);
        samples.rendered(.88f);
        samples.tick(11.44f);
        check(Math.abs(samples.finish(11.44f) - 4) < .001, "低帧率忽略了帧内时间");
        samples.clear();
        samples.tick(0);
        samples.rendered(.1f);
        samples.tick(0);
        samples.rendered(.12f);
        samples.rendered(.38f);
        samples.rendered(.65f);
        samples.tick(6.2f);
        check(Math.abs(samples.finish(6.2f) - 4) < .001, "多次渲染的视角增量未合并计时");
        for (float invalid : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY}) {
            check(SustainedForceMath.throwPower(28, 4.5, invalid) == 0, "无效上界触发甩出");
        }
        check(SustainedForceMath.throwPower(2, 4.5, Float.MAX_VALUE) == 0, "客户端自行增加甩出力度");
        check(SustainedForceMath.throwPower(6, 4.5, 20) == SustainedForceMath.throwPower(6, 4.5), "服务端判定被放大");
    }

    /**
     * 客户端最后一次视角和松手一起迟到。对照真正停手、轻微回正、反向和超时。
     */
    private static void delayedRelease() {
        var server = new SustainedForceMath.TurnWindow();
        var local = new SustainedForceMath.TurnLimit();
        for (int side : new int[]{-1, 1}) {
            for (int pause = 1; pause <= 14; ++pause) {
                server.clear();
                local.clear();
                float yaw = side * 170;
                local.tick(yaw);
                for (int i = 0; i < 4; ++i) {
                    server.sample(side * 6, false);
                    yaw = net.minecraft.util.Mth.wrapDegrees(yaw + side * 6);
                    local.tick(yaw);
                }
                double before = server.rate();
                for (int i = 0; i < pause; ++i) server.sample(0, false);
                check(local.finish(yaw + side * 6) == 6 && local.continuousLimit() == 6, "没有识别跨角度边界的连续转动");
                double renewed = server.interruptedRate(side * 6, pause, local.continuousLimit());
                boolean allowed = pause >= 2 && pause <= 9;
                check(renewed == (allowed ? before : 0), "漏掉断续输入或沿用过期转速 " + pause);
                check(server.interruptedRate(-4 * side, pause, 32) == renewed, "小幅回正改变了已验证的速度");
                check(server.interruptedRate(-9 * side, pause, 32) == 0, "反向甩出沿用了旧方向");
                check(server.interruptedRate(6 * side, pause - 1, 32) == 0, "期间有抓点更新仍判为停顿");
                for (float invalid : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY}) {
                    check(server.interruptedRate(0, pause, invalid) == 0, "无效连续转速恢复了甩动");
                }
                check(SustainedForceMath.throwPower(server.interruptedRate(0, pause, 4), 4.5) == 0, "慢转被误判为猛甩");
                check(Math.abs(server.rate()) <= Math.abs(before), "松手预判修改了实时跟随");
                for (int i = 0; i < 4; ++i) local.tick(yaw + side * 6);
                check(local.finish(yaw + side * 12) == 6 && local.continuousLimit() == 0, "停稳后轻微转动带回旧惯性");
                server.clear();
                check(server.interruptedRate(0, pause, 32) == 0, "接续了其他会话的转动");
            }
            local.clear();
            local.tick(0);
            local.tick(10 * side);
            local.tick(0);
            local.tick(10 * side);
            check(local.continuousLimit() == 0, "左右抖动被视为连续转动");
            local.tick(15 * side);
            check(local.continuousLimit() == 5, "连续上界未取相邻两次的较低值");
            server.sample(10 * side, false);
            for (int i = 0; i < 6; ++i) server.sample(0, false);
            check(server.interruptedRate(10 * side, 7, 32) == 0, "服务端只有一次转动就恢复甩出");
        }
    }

    private static void supportTravel() {
        for (var region : HitRegion.values()) {
            for (double taut : new double[]{.29, .93, 1.4, 1.95}) {
                double prior = 0;
                for (int i = 0; i <= 600; i++) {
                    double amount = i * .01;
                    double y = SustainedForceMath.liftTravel(region, amount, taut, 2.4);
                    check(amount > taut || y == amount, "绷紧前不应压缩操作行程");
                    check(y >= prior && y <= taut + 2.4 && y <= amount + 1e-9, "上提高度跳变或越界");
                    prior = y;
                }
                check(prior == taut + 2.4, "大幅抬头未达到上限");
            }
        }
        var forward = new Vec3(0, 0, 1);
        var right = new Vec3(-1, 0, 0);
        for (int i = -20; i <= 20; i++) {
            var pull = new Vec3(.1 * i, 4, -.1 * i);
            var bias = SustainedForceMath.gripBias(pull, forward, right, 2.16);
            check(bias.y == 0 && Math.abs(bias.x) <= .5 && bias.z >= -.28 && bias.z <= .12001, "抓点偏心超限");
        }
        check(GripProjection.toward(forward.scale(-2), forward, .58, right).lengthSqr() == 0, "不应把背后的模型拉到镜头前");
        check(GripProjection.toward(forward.scale(.2), forward, .58, right).lengthSqr() == 0, "过近时仍在补偿");
        check(GripProjection.toward(new Vec3(.5, Double.NaN, 2), forward, .58, right).lengthSqr() == 0, "无效抓点传入姿态");
        check(GripProjection.toward(new Vec3(.4, 0, 2), forward, .25, Vec3.ZERO).x < -.2, "小幅横移没有跟上");
        for (double speed : new double[]{.04, .22, .58, .78, .90}) checkProjection(forward, speed);
    }

    /**
     * 同时覆盖自定义低速、两版旧配置、新默认值和配置上限。
     */
    private static void checkProjection(Vec3 forward, double speed) {
        for (double distance : new double[]{.41, 1.5, 2.42, 3.3, 4.5}) {
            for (int i = 0; i <= 180; i++) {
                var p = forward.scale(distance).yRot((float) Math.toRadians(i)).add(0, .43, 0);
                var a = GripProjection.toward(p, forward, speed, Vec3.ZERO);
                var b = GripProjection.toward(new Vec3(-p.x, p.y, p.z), forward, speed, Vec3.ZERO);
                check(a.x == -b.x && a.z == b.z && a.y == 0, "左右补偿不对称或带入高度");
                check(a.length() <= Math.min(.24 * distance, Math.min(.60, speed)) + 1.e-6, "第一人称补偿超过配置或半径上限");
                check(Math.abs(p.x + a.x) <= Math.abs(p.x) + 1.e-9, "补偿远离目标");
                for (double advance : new double[]{.02, .32, 1.4}) {
                    var progress = a.normalize().scale(advance);
                    var caught = GripProjection.toward(p, forward, speed, progress);
                    check(caught.length() <= a.length() + Math.min(advance, .57) + .00001, "超出实际收到的位移");
                    check(caught.length() <= Math.min(.50 * distance, 1.17) + .00001 && caught.y == 0, "抓点补偿越界");
                    check(GripProjection.toward(p, forward, speed, progress.scale(-1)).equals(a), "反向运动不能扩大补偿");
                }
            }
        }
    }

    /**
     * 反复换向约每秒一点六次，随后突然停稳，检查速度及左右对称性。
     */
    private static void swing(double speed) {
        var start = new Vec3(0, 0, 2.42);
        var at = start;
        var prior = Vec3.ZERO;
        var last = start;
        for (int tick = 1; tick <= 140; tick++) {
            double angle = tick <= 128 ? 14 * Math.sin(tick * Math.PI / 6.4) : 0;
            var target = start.yRot((float) -Math.toRadians(angle));
            var lead = target.subtract(last);
            var error = SustainedForceMath.carryError(at, target, 0);
            var v = SustainedForceMath.carryVelocity(prior, Vec3.ZERO, error, lead, speed);
            var mirror = SustainedForceMath.carryVelocity(prior.scale(-1), Vec3.ZERO, error.scale(-1), lead.scale(-1), speed);
            check(v.add(mirror).lengthSqr() < 1.e-9, "反向横摆响应不一致");
            check(v.length() <= speed + .00001 && v.distanceTo(prior) <= .26501, "反复换向超出加速度或速度上限");
            at = at.add(v);
            check(at.distanceTo(target) < .50, "重复换向时出现滞留");
            prior = v.scale(.91);
            last = target;
        }
        check(at.distanceTo(start) < .02 && prior.length() < .012, "急停后仍在持续摆动");
    }

    /**
     * 大转角会进入另一段限加速度曲线，验证半秒掉头时能追上且不会径直穿过持有者。
     */
    private static void rapidTurn() {
        for (int side : new int[]{1, -1}) {
            var start = new Vec3(0, 0, 1.96);
            var at = start;
            var last = start;
            var prior = Vec3.ZERO;
            double peak = 0;
            for (int tick = 1; tick <= 24; ++tick) {
                double angle = side * Math.min(tick, 10) * 18;
                var target = start.yRot((float) -Math.toRadians(angle));
                var error = SustainedForceMath.carryError(at, target, 18 * side);
                var v = SustainedForceMath.carryVelocity(prior, Vec3.ZERO, error, target.subtract(last), .78);
                check(v.length() <= .78001 && v.distanceTo(prior) <= .42501, "快速掉头超出配置上限");
                peak = Math.max(peak, v.length());
                at = at.add(v);
                check(at.length() > 1.5 && at.length() < 2.7, "快速掉头抵近玩家或甩离过远");
                prior = v.scale(.91);
                last = target;
            }
            check(peak > .60 && at.distanceTo(last) < .02 && prior.length() < .012, "快速掉头未追上或没有收稳");
        }
    }

    private static void bodyOrbit() {
        var orbit = new SustainedForceMath.BodyOrbit();
        for (int side : new int[]{1, -1}) {
            orbit.clear();
            float lastYaw = orbit.step(157, 172);
            double speed = 0, sum = 0;
            for (int i = 1; i <= 67; i++) {
                float yaw = net.minecraft.util.Mth.wrapDegrees(172 + side * 8f * Math.min(45, i));
                float next = orbit.step(-45, yaw);
                double step = net.minecraft.util.Mth.wrapDegrees(next - lastYaw);
                check(Math.abs(step) <= 16.001 && Math.abs(step - speed) <= 4.101, "肩胯转动不连续");
                speed = step;
                sum += step;
                lastYaw = next;
            }
            check(Math.abs(sum - 360 * side) < .16 && Math.abs(speed) < .1, "绕圈后抓取面未对齐");
        }
        orbit.clear();
        check(orbit.step(-42, 127) == -42, "重新提起时残留旧朝向");
        check(Float.isFinite(orbit.step(10, Float.NaN)), "异常视角污染跟转");
    }

    private static void descent() {
        var drop = new SustainedForceMath.FlightDescent();
        var prior = new Vec3(0, 3.13, -1);
        var eye = Vec3.ZERO;
        var tip = new Vec3(2.2, 4.7, 0);
        var near = new Vec3(2.2, 3.8, 0);
        check(!drop.accept(0, prior, eye, tip, 4.5, false), "地面误用快速下降");
        check(!drop.accept(1, eye, eye, tip, 4.5, true), "普通超距没有断开");
        for (int i = 0; i < 5; ++i)
            check(drop.accept(10 + i, i == 0 ? prior : eye, eye, tip, 4.5, true) && drop.waiting(), "合并下降未留出自由下落时间");
        check(!drop.accept(15, prior, eye, tip, 4.5, true), "连续下降延长了等待");
        drop.clear();
        check(drop.accept(20, prior, eye, near, 4.5, true) && !drop.waiting(), "未越界时应保持受力");
        check(drop.accept(21, eye, eye, tip, 4.5, true) && drop.waiting(), "漏掉下一刻的下降余量");
        check(drop.accept(22, eye, eye, near, 4.5, true) && !drop.waiting(), "回到范围仍无受力");
        check(!drop.accept(23, eye, eye, tip, 4.5, true), "恢复后重复使用等待");
        drop.clear();
        check(!drop.accept(30, prior, eye, tip.add(0, .5, 0), 4.5, true), "远端抓点进入等待");
        drop.clear();
        check(!drop.accept(31, prior.add(0, 1, 0), eye, tip, 4.5, true), "大幅垂直位移未解除");
        check(!drop.accept(32, prior.add(0, 0, 4), eye, tip, 4.5, true), "横向离开时仍保留抓取");
        check(!drop.accept(33, prior, eye, tip, 3, true), "未遵守自定义距离");
        check(!drop.accept(34, eye, prior, tip, 1, true), "上升误用下降判定");
        check(!drop.accept(36, prior, eye, new Vec3(4.7, .3, 0), 4.5, true), "水平超距误用下降判定");
    }

    private static void impact() {
        var stroke = new GripImpactMotion();
        for (int i = 0; i < 10; i++) stroke.sample(3, 5.5, false);
        check(stroke.downwardSpeed() == 0, "平稳放下误触下砸");
        stroke.clear();
        stroke.sample(8, 5.5, false);
        check(stroke.downwardSpeed() == 0, "单次小幅低头误触下砸");
        stroke.sample(9, 5.5, false);
        check(stroke.downwardSpeed() > .6, "连续下压没有施力");
        stroke.sample(-4, 5.5, false);
        check(stroke.downwardSpeed() == 0, "回抬仍在施力");
        stroke.sample(24, 5.5, true);
        check(stroke.downwardSpeed() > .9, "松手前的下甩丢失");
        for (int i = 0; i < 4; i++) stroke.sample(0, 5.5, false);
        check(stroke.downwardSpeed() == 0, "下砸没有及时结束");
        check(GripImpactMotion.strength(.1, 0, .98, false, true) == 0, "贴墙滑动误伤");
        check(GripImpactMotion.strength(0, .87, 0, false, false) == 0, "飞行下降误伤");
        check(GripImpactMotion.strength(0, .67, 0, true, false) > 1, "快速下砸无伤害");
        check(GripImpactMotion.strength(.73, 0, .73, false, false) > 1, "快速撞墙无伤害");
        var jump = new GripJumpInput();
        jump.edge(true);
        jump.edge(false);
        jump.edge(true);
        check(jump.next(true) && !jump.next(true) && jump.next(true), "双击被合成一次");
        check(jump.next(true) && !jump.next(false) && !jump.next(false), "松开跳跃键仍有残留");
        for (var region : HitRegion.values()) {
            var wave = new GripStruggle(region, 117);
            int moving = 0;
            float maxArm = 0, maxLeg = 0, maxNeck = 0, maxTwist = 0;
            for (int tick = 0; tick < 200; tick++) {
                wave.step(tick, true, 1);
                boolean any = false;
                for (boolean arm : new boolean[]{false, true})
                    for (boolean left : new boolean[]{false, true}) {
                        var limb = wave.sample(arm, left);
                        boolean active = limb.tuck() != 0 || limb.fore() != 0 || limb.out() != 0;
                        if ((arm ? region.arm() : region.leg()) && left == region.left())
                            check(!active && limb.tip() == 0, "承重侧参与了挣扎 " + region);
                        check(Math.abs(limb.fore()) <= 1.09 && limb.tuck() >= 0 && limb.tuck() <= .361, "游离关节越界");
                        if (arm) maxArm = Math.max(maxArm, Math.abs(limb.fore()));
                        else maxLeg = Math.max(maxLeg, Math.abs(limb.fore()));
                        maxNeck = Math.max(maxNeck, Math.abs(wave.neck(1)));
                        maxTwist = Math.max(maxTwist, Math.abs(wave.twist(1)));
                        any |= active;
                    }
                if (any) moving++;
            }
            check(moving == 118, "五秒内的挣扎节奏异常");
            check(maxArm > .85 && maxLeg > .75 && maxTwist > .85, "自由肢体或身体的挣扎幅度不足");
            check(region == HitRegion.HEAD || region.ear() ? maxNeck == 0 : maxNeck > .8, "颈部挣扎没有随承重点切换");
            wave.step(200, false, 1);
            check(wave.sample(false, true).tuck() == 0, "松手后仍然踢腿");
        }
        System.out.println("通过下砸与撞墙、轻放、跳跃双击、十八区域承重侧隔离和挣扎节奏检查");
    }

    private static void hands() {
        var solver = new HandLinkIk();
        for (float yaw : new float[]{0, 90, -133, 180}) {
            var front = HandLinkIk.forward(yaw);
            for (int sign : new int[]{1, -1})
                for (boolean single : new boolean[]{true, false}) {
                    var side = HandLinkIk.left(front).scale(sign);
                    var root = new Vec3(3000000.3125, 75.1, -2700000.875);
                    var player = root.add(0, 1.29, 0).add(side.scale(.35));
                    var maid = root.add(0, 1.12, 0).add(front.scale(.93)).add(side.scale(.235));
                    var toward = HandLinkIk.meet(player, .5859375, maid, .51, maid.add(0, -.5, 0),
                            front, sign > 0, single);
                    check(toward.subtract(root).dot(side) > .1, "配对双手交叉");
                    check(toward.distanceTo(maid) <= .51001, "女仆前臂过伸");
                    if (single) check(Math.abs(toward.distanceTo(maid) - .51) < .00001, "原生单段臂长发生变化");
                    var hand = toward.subtract(front.scale(.032));
                    var solution = solver.solve(player, hand, .234375, .3515625, front, sign > 0);
                    check(solution != null && solution.palm().distanceTo(hand) < .0001, "玩家掌心没有到达女仆手侧");
                    check(Math.abs(solution.elbow().distanceTo(player) - .234375) < .0001, "玩家上臂被拉伸");
                    check(Math.abs(solution.elbow().distanceTo(solution.palm()) - .3515625) < .0001, "玩家前臂被拉伸");
                    check(solution.elbow().y < Math.min(solution.palm().y, player.y), "牵手时手肘翻到手掌上方");
                }
        }
        System.out.println("通过双方左右手配对、玩家臂长、单段手臂和分段手臂落点检查");
    }

    private static void reach() {
        var id = new UUID(125, 628);
        for (int step = GripReach.NEAR; step <= GripReach.FAR; step++) {
            var update = new ForceSessionUpdatePacket(id, 654 + step, new Vec3(.625, .5, -.125), step);
            roundTrip(update, ForceSessionUpdatePacket.STREAM_CODEC);
            check(Math.abs(GripReach.radius(step) - (1.7 + step * .2)) < .0001, "滚轮档位对应距离不对");
        }
        check(GripReach.scroll(0, 1) == -1 && GripReach.scroll(-1, -1) == 0, "滚轮方向或复位错误");
        check(GripReach.scroll(0, 500) == GripReach.NEAR && GripReach.scroll(0, -50) == GripReach.FAR, "档位越界");
        check(GripReach.scroll(4, Double.NaN) == 4, "无效滚动改变了距离");
        double shortArc = GripImpactMotion.normalSpeed(.42, .25);
        check(GripImpactMotion.strength(shortArc, 0, .41, false, false) > 0, "近墙减速丢失上一刻的正撞动量");
        check(GripImpactMotion.normalSpeed(-.6, .18) == .18, "反向移动错误累计动量");
        check(GripImpactMotion.normalSpeed(.8, .04) == .04, "擦边滑动错误累计动量");
        System.out.println("通过滚轮十二档、距离包、近墙转向与擦边检查");
    }

    public static void main(String[] args) {
        hands();
        reach();
        impact();
        packets();
        wrist();
        joints();
        shoeContact();
        release();
        releaseLimit();
        delayedRelease();
        descent();
        inertia();
        supportTravel();
        for (double speed : new double[]{.58, .78, .90}) swing(speed);
        rapidTurn();
        bodyOrbit();
        System.out.println("通过 " + packetChecks + " 组网络编解码、全身承重、升幅、腕点回退、转向归位、快摆、抓点补偿、限帧和迟到松手、3000 组鞋面高度和 20000 组双段骨长检查");
    }
}
