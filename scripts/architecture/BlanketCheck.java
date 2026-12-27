package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.compat.network.BlanketPullPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** 用不对称的轮廓检查被面不能带着身体鼓包一起滑动，覆盖四角、拾取、落布与材质。 */
public final class BlanketCheck {
    private static void require(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }

    private static BlanketSupport.Part box(BlanketSupport.Role role, double x, double y, double z,
                                          double width, double height, double length) {
        var corners = new ArrayList<Vec3>();
        for (int i = 0; i < 8; i++)
            corners.add(new Vec3(x + ((i & 1) == 0 ? 0 : width), y + ((i & 2) == 0 ? 0 : height),
                    z + ((i & 4) == 0 ? 0 : length)));
        return new BlanketSupport.Part(role.name(), role, corners);
    }

    private static BlanketSurface.Mesh sample() {
        var frame = new BlanketSupport.Frame(new BlanketBed(BlockPos.ZERO, Direction.NORTH), "test", "blanket",
                List.of(box(BlanketSupport.Role.HEAD, -.22, .57, .21, .44, .35, .45),
                        box(BlanketSupport.Role.BODY, -.2, .57, .66, .4, .18, 1.1),
                        box(BlanketSupport.Role.TAIL, .03, .7, 1.42, .35, .48, .19)), 123, 1);
        return BlanketSurface.build(frame, null);
    }

    private static void testLining(BlanketSurface.Mesh mesh, float[] vertices) {
        int offset = 0;
        for (int z = 0; z < mesh.rows(); z++) for (int x = 0; x < mesh.columns(); x++) {
            if (!mesh.cell(x, z)) continue;
            for (int i = 0; i < 4; i++) {
                int top = offset + i * 8;
                int bottom = offset + (i == 0 ? 4 : 8 - i) * 8;
                float drop = vertices[top + 1] - vertices[bottom + 1];
                require(vertices[top] == vertices[bottom] && vertices[top + 2] == vertices[bottom + 2]
                        && drop > 0 && drop < BlanketSurface.CLEARANCE, "内衬穿出或与外层使用了不同的对角线");
            }
            offset += 64;
            if (!mesh.cell(x - 1, z)) offset += 32;
            if (!mesh.cell(x + 1, z)) offset += 32;
            if (!mesh.cell(x, z - 1)) offset += 32;
            if (!mesh.cell(x, z + 1)) offset += 32;
        }
        require(offset == vertices.length, "封边顶点数不匹配");
    }

    private static void testMesh(BlanketSurface.Mesh base) {
        var drape = new BlanketDrape();
        var plain = BlanketDrawMesh.bake(base).vertices();
        int supported = 0;
        for (int grip : new int[]{0, 100, 200, 256, 356, 456}) {
            var fold = BlanketFold.CLOSED.pull(grip, 1620);
            var frame = new BlanketMotion().sample(fold, -1, 0);
            var moved = drape.update(base, frame);
            var result = drape.draw();
            require(drape.update(base, frame) == moved && drape.draw() == result, "静止布面重复生成");
            var vertices = result.vertices();
            require(vertices.length == plain.length, "封边拓扑改变");
            testLining(moved, vertices);
            for (int i = 0; i < vertices.length; i++) {
                require(Float.isFinite(vertices[i]), "顶点异常");
                if (i % 8 >= 6) require(vertices[i] == plain[i], "纹理沿被面滑动");
            }
            for (int x = 0; x <= moved.columns(); x++) for (int row = 0; row <= moved.rows(); row++) {
                int k = moved.index(x, row);
                var p = moved.points()[k];
                if (row > 0) require(p.z >= moved.points()[moved.index(x, row - 1)].z - 1e-8, "布面翻转");
                require(Math.abs(moved.normals()[k].lengthSqr() - 1) < 1e-5, "法向量异常");
                if (base.tailParts() > 0 && p.x > .06 && p.x < .31 && p.z > 1.45 && p.z < 1.57) {
                    supported++;
                    require(p.y > 1.21, "形变后布面穿过尾巴");
                }
            }
            double x = BlanketFold.x(grip) * .64;
            var target = moved.points()[moved.index((int) Math.round((x - moved.xMin()) / moved.step()),
                    BlanketFold.foot(grip) ? moved.rows() - 2 : 2)];
            var pick = BlanketPick.find(moved, target.add(.002, 1, .002), new Vec3(0, -1, 0), 2);
            require(pick != null && BlanketFold.foot(pick.grip()) == BlanketFold.foot(grip), "材质行命中错误");
            require(Math.abs(pick.travel(target.add(.002, 1, .002), new Vec3(0, -1, 0))) < 1e-8,
                    "拾取与拖动使用了不同的初始高度");
        }
        if (base.tailParts() > 0) require(supported > 12, "没有采到尾巴上方的点");
        for (int i = 0; i <= BlanketTuck.DURATION * 4; i++) {
            var tuck = BlanketTuck.at(i / 4.);
            var frame = new BlanketMotion.Frame(0, 0, 0, 0, -1, 0, tuck);
            var result = drape.update(base, frame);
            for (double x : new double[]{-.2, .2}) {
                var edge = BlanketDrape.edge(result, x);
                var flat = BlanketDrape.edge(base, x);
                require(Math.abs(edge.z - flat.z - tuck.offset()) < 1e-6, "手掌目标与被沿不同步");
            }
        }
        require(drape.update(base, BlanketMotion.Frame.FLAT) == base, "盖完没有回到基础被面");
        var settled = drape.draw();
        for (int age : new int[]{54, 62}) {
            drape.update(base, new BlanketMotion.Frame(0, 0, 0, 0, -1, 0, BlanketTuck.at(age)));
            require(drape.draw() == settled, "收手时重复生成静止网格");
        }
    }

    private static void testHands(BlanketSurface.Mesh base) {
        var lower = new BlanketReach.Arm(new Vec3(0, .60, .77), new Vec3(.32, .63, 1.05), .49, false);
        var upper = new BlanketReach.Arm(new Vec3(.08, .85, .75), new Vec3(.39, 1.08, .88), .52, false);
        var fit = new BlanketReach();
        fit.select(base, lower, upper);
        require(!Double.isFinite(fit.grip(true)) && Double.isFinite(fit.grip(false)), "压住的手被带动");
        double x = fit.grip(false);
        fit.select(base, upper, lower);
        require(x == fit.grip(false), "同一轮自盖换了抓点");
        var drape = new BlanketDrape();
        double high = 0;
        for (int tick = 19; tick <= 49; tick++) {
            var fitted = fit.fit(BlanketTuck.at(tick), base);
            high = Math.max(high, fitted.lift());
            var mesh = drape.update(base, new BlanketMotion.Frame(0, 0, 0, 0, -1, 0, fitted));
            var palm = BlanketDrape.edge(mesh, x).add(0, .014 + BlanketShape.SURFACE_OFFSET, 0);
            require(palm.distanceTo(upper.shoulder()) < upper.length() + .008, "手掌超出臂长");
        }
        require(high > .05, "仅有水平位移，缺少提布");
    }

    private static void testSleep() {
        var closed = BlanketFold.CLOSED;
        var hood = closed.pull(100, -BlanketFold.HOOD);
        require(hood.hooded() && hood.headLeft() == hood.headRight() && hood.flip(100).closed(),
                "蒙头后不能点按恢复到领口");
        var gathered = new BlanketFold(0, 0, 2400, 720);
        var partial = gathered.pull(BlanketFold.grip(-.4, false), -BlanketFold.HOOD / 2);
        require(partial.footLeft() == 1200 && partial.footRight() == 720, "拉过领口时被角没有独立展开");
        require(partial.pull(100, -BlanketFold.HOOD).equals(hood), "拉到头顶后没有盖住双脚");
        require(hood.pull(100 | BlanketFold.FOOT, 480).footRight() == 480, "蒙住头时不能单独掀脚口");
        var old = new BlanketFold(520, 1701, 37, 0);
        require(old.pack() == (520L | 1701L << 12 | 37L << 24), "旧存档位序改变");
        var mixed = new BlanketFold(-1500, 1500, 140, 400);
        require(BlanketRoutine.next(mixed, false) == BlanketRoutine.UNCOVER, "蒙头时应先推开");
        require(BlanketRoutine.UNCOVER.finish(mixed).equals(new BlanketFold(0, 1500, 140, 400)), "推开时带跑另一边");
        require(BlanketRoutine.next(old, false) == BlanketRoutine.RETUCK, "掀开后没有整理");
        require(BlanketRoutine.delay(hood, 1) < BlanketRoutine.delay(old, 0)
                && BlanketRoutine.delay(old, 1) < BlanketRoutine.delay(closed, 0), "反应时间顺序错误");
        var shape = new BlanketSupport.Frame(new BlanketBed(BlockPos.ZERO, Direction.EAST), "test", "hood",
                List.of(box(BlanketSupport.Role.HEAD, -.21, .58, .24, .42, .41, .42),
                        box(BlanketSupport.Role.HEAD_DETAIL, .1, .85, .27, .14, .41, .12),
                        box(BlanketSupport.Role.BODY, -.19, .58, .67, .38, .22, 1.06)), 123, 2);
        var base = BlanketSurface.build(shape, null);
        var drape = new BlanketDrape();
        var reach = new BlanketReach();
        var first = drape.update(base, BlanketMotion.animate(BlanketRoutine.FIRST, closed, 7, reach, base), shape);
        require(BlanketDrape.edge(first, 0).z > 1.34, "首次落布没有盖在下半身");
        var moved = drape.update(base, new BlanketMotion().sample(hood, -1, 0), shape);
        require(BlanketDrape.edge(moved, 0).z < .06, "被沿没有越过头顶");
        var board = BlanketPick.find(moved, new Vec3(.43, 2, .152), new Vec3(0, -1, 0), 3);
        require(board != null && board.point().y >= .82, "蒙头后床头板穿出");
        var blue = new BlanketSupport.Frame(shape.bed(), shape.backend(), shape.modelId(), shape.parts(),
                shape.tick(), shape.generation(), BlanketSupport.Headboard.BLUE);
        var blueBase = BlanketSurface.build(blue, null);
        var blueMesh = new BlanketDrape().update(blueBase, new BlanketMotion().sample(hood, -1, 0), blue);
        var post = BlanketPick.find(blueMesh, new Vec3(.43, 2, .152), new Vec3(0, -1, 0), 3);
        require(post != null && post.point().y >= 1.04, "蓝床立柱没有支撑被面");
        var ray = BlanketPick.find(moved, new Vec3(.16, 2, .33), new Vec3(0, -1, 0), 3);
        require(ray != null && ray.point().y > 1.27 && !BlanketFold.foot(ray.grip()), "蒙头时耳朵穿出或无法拾取");
        // 迷你酒狐的肩点离被沿更远，推被目标要沿同一条布边后退，不得拉长手臂。
        moved = drape.update(base, BlanketMotion.animate(BlanketRoutine.UNCOVER, hood, 22, reach, base), shape);
        int col = (int) Math.round((-.25 - moved.xMin()) / moved.step());
        var wanted = moved.points()[moved.index(col, 0)];
        var touch = moved.points()[moved.index(col, moved.rows() / 2)];
        Vec3 shoulder = touch.add(.08, -.14, 0);
        var reachPoint = BlanketDrape.reachableUnder(moved, wanted, shoulder, .31, -.132);
        require(reachPoint.z > wanted.z && reachPoint.x == wanted.x
                && Math.abs(reachPoint.add(0, -.132, 0).distanceTo(shoulder) - .31 * .985) < 1e-6,
                "短臂推被没有停在可达范围的边缘");
        boolean onCloth = false;
        for (int row = 0; row < moved.rows(); row++) {
            var a = moved.points()[moved.index(col, row)];
            var b = moved.points()[moved.index(col, row + 1)];
            if (a.z <= reachPoint.z && b.z >= reachPoint.z && b.z > a.z)
                onCloth |= a.lerp(b, (reachPoint.z - a.z) / (b.z - a.z)).distanceToSqr(reachPoint) < 1e-12;
        }
        require(onCloth && BlanketDrape.reachableUnder(moved, touch, shoulder, .31, -.132) == touch,
                "掌心离开被面或可达点发生漂移");
        var half = drape.update(base, new BlanketMotion().sample(mixed, -1, 0), shape);
        require(BlanketDrape.edge(half, -.45).z < .36 && BlanketDrape.edge(half, .45).z > 1, "反向两角互相抵消");
        var from = new BlanketFold(0, 0, 2400, 2400);
        var feet = drape.update(base, new BlanketMotion().sample(from, -1, 0), shape);
        for (int c = 0; c <= feet.columns(); c++) {
            int k = feet.index(c, feet.rows());
            require(feet.points()[k].y - feet.support()[k] < .052, "松手后脚口悬空");
        }
        int edge = feet.index(feet.columns(), feet.rows());
        require(feet.points()[edge].x < base.points()[edge].x - .035 && feet.points()[edge].x > .5,
                "松手后垂下的布边没有向床侧收拢");
        for (var action : BlanketRoutine.values()) {
            if (action == BlanketRoutine.REST) continue;
            var beginning = action == BlanketRoutine.UNCOVER ? hood : action == BlanketRoutine.RETUCK ? from : closed;
            var target = action.finish(beginning);
            require(BlanketRoutine.at(action.clock(123456)) == action, "动作时钟错误");
            for (int age = 0; age <= action.duration; age++) {
                var frame = BlanketMotion.animate(action, beginning, age, reach, base);
                var mesh = drape.update(base, frame, shape);
                for (int c = 0; c <= mesh.columns(); c++) for (int r = 1; r <= mesh.rows(); r++) {
                    var p = mesh.points()[mesh.index(c, r)];
                    require(p.z >= mesh.points()[mesh.index(c, r - 1)].z - 1e-8 && Double.isFinite(p.y), "整理时网格翻面");
                }
                if (age == action.duration) {
                    var end = new BlanketMotion().sample(target, -1, 0);
                    require(frame.distance(end) < 1e-7 && !frame.kick().moving() && frame.tuck().reach() == 0, "终帧跳变");
                }
            }
            if (action.kick()) {
                require(!target.closed() && BlanketRoutine.next(target, false) == BlanketRoutine.RETUCK, "踢开后没有回盖");
                require(BlanketKick.at(action, 9).bend() > .9 && BlanketKick.at(action, 16).stretch() > .95, "缺少先屈膝后伸腿");
            }
        }
    }

    public static void main(String[] args) {
        var random = new Random(12713);
        BlanketFold state = BlanketFold.CLOSED;
        for (int i = 0; i < 10000; i++) {
            int grip = BlanketFold.grip(random.nextDouble() * 1.5 - .75, random.nextBoolean());
            int delta = random.nextInt(-BlanketFold.TRAVEL, BlanketFold.TRAVEL + 1);
            state = state.pull(grip, delta);
            require(BlanketFold.unpack(state.pack()).equals(state), "四角开度存取不一致");
            long packed = state.held(grip);
            require((packed >>> BlanketFold.GRIP_SHIFT) == grip + 1 && BlanketFold.unpack(packed).equals(state),
                    "握点与蒙头符号串位");
            require(state.headLeft() + state.footLeft() <= BlanketFold.LIMIT
                    && state.headRight() + state.footRight() <= BlanketFold.LIMIT, "两头交叉");
        }
        var left = BlanketFold.CLOSED.pull(0, 1827);
        require(left.headLeft() == 1827 && left.headRight() == 0 && left.footLeft() == 0 && left.footRight() == 0,
                "单角牵拉带走了其他角");
        require(left.pull(0, -1827).equals(BlanketFold.CLOSED), "原角不能拉回");
        for (var direction : Direction.Plane.HORIZONTAL) {
            var bed = new BlanketBed(new BlockPos(18000203, 103, -20123011), direction);
            var p = new Vec3(-.211, .82, 1.477);
            require(bed.local(bed.world(p)).distanceToSqr(p) < 1e-14, "床局部坐标往返错误");
        }
        var motion = new BlanketMotion();
        motion.sample(BlanketFold.CLOSED, -1, 0);
        motion.sample(left, 0, 1);
        require(motion.sample(left, 0, 4).lift() > .1, "提布没有高度");
        var held = motion.sample(left, 0, 11);
        require(held.lift() > 0 && held.lift() < .05 && held == motion.sample(left, 0, 15),
                "停住后被沿未垂落或仍在逐帧分配");
        motion.sample(left, -1, 16);
        require(motion.sample(left, -1, 21).lift() == 0 && motion.sample(left, -1, 21).headL() == 1827. / 4096,
                "松手时开度改变");
        require(new BlanketPullPacket(1, 7, BlanketPullPacket.Action.GRAB, 456, 0,
                new Vec3(.7, BlanketFold.MIN_SURFACE_Y, 2.3)).wellFormed(), "垂到地面附近的被角抓不到");
        require(!new BlanketPullPacket(1, 7, BlanketPullPacket.Action.GRAB, 456, 0,
                new Vec3(.7, -.01, 2.3)).wellFormed(), "允许拾取床板下方地面内的点");
        require(!new BlanketPullPacket(1, 7, BlanketPullPacket.Action.GRAB, 0, 0,
                new Vec3(Double.NaN, .75, 1)).wellFormed(), "异常点被接受");
        require(!new BlanketPullPacket(1, 7, BlanketPullPacket.Action.MOVE, 455, 9000, Vec3.ZERO).wellFormed(),
                "越界开度被接受");
        require(!new BlanketPullPacket(1, 7, BlanketPullPacket.Action.GRAB, 0, 0, new Vec3(.48, .69, 1))
                .wellFormed(), "点击右侧却握住了左角");
        for (int i = -50; i <= 50; i++) {
            var eye = new Vec3(-1.36, 1.12, .5);
            var view = new Vec3(.7, i * .005, .68).normalize();
            var point = eye.add(view.scale(2.25));
            var hit = new BlanketPick.Hit(point, 2.25, 0, 1.1);
            require(Math.abs(hit.travel(eye, view)) < 1e-8, "平视时按下即漂移");
            require(Math.abs(hit.travel(eye.add(0, 0, .22), view) - .2) < 1e-8, "平视时无法沿床边移动");
        }
        testSleep();
        testHands(sample());
        testMesh(sample());
        testMesh(BlanketDrape.fixed());
        System.out.println("通过蒙头、整理、踢被、贴边、四角拾取、手掌落点、布面支撑、封边和缓存检查");
    }
}
