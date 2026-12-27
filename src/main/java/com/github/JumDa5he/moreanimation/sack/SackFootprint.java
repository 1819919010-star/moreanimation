package com.github.JumDa5he.moreanimation.sack;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 按原体型、姿势和同步倾角构造低成本的定向袋体命中区。只在输入或接触检测时使用。 */
public final class SackFootprint {
    public static final int SHELL_HIT = 127;
    public record Hit(EntityMaid maid, Vec3 point, Vec3 pivot, double distance) {}

    private record Body(Vec3 base, Vec3 along, Vec3 across, Vec3 depth, double length, double radius) {
        Vec3 local(Vec3 point) {
            Vec3 d = point.subtract(base);
            return new Vec3(d.dot(across), d.dot(along), d.dot(depth));
        }
        Vec3 world(double x, double y, double z) {
            return base.add(across.scale(x)).add(along.scale(y)).add(depth.scale(z));
        }
        AABB box(double lo, double hi, double width) {
            double r = width * radius;
            return new AABB(-r,lo*length,-.86*r,r,hi*length,.86*r);
        }
        double distance(Vec3 eye, Vec3 end, double reach) {
            Vec3 localEye = local(eye), localEnd = local(end);
            double distance = segment(box(0,.18,1.42),localEye,localEnd);
            distance = Math.min(distance, segment(box(.18,.75,1.27),localEye,localEnd));
            distance = Math.min(distance, segment(box(.75,1,.78),localEye,localEnd));
            return distance <= reach ? distance : Double.POSITIVE_INFINITY;
        }
        private static double segment(AABB box, Vec3 from, Vec3 to) {
            if (box.contains(from)) return 0;
            return box.clip(from,to).map(from::distanceTo).orElse(Double.POSITIVE_INFINITY);
        }
    }
    private SackFootprint() {}

    private static double radius(EntityMaid maid) {
        return Math.max(.34*SackPhysics.restHeight(maid)/1.5, .58*SackPhysics.restWidth(maid));
    }
    public static Vec3 support(EntityMaid maid, double time) {
        double yaw = Math.toRadians(SackPhysics.of(maid).yaw(time));
        double bearing = yaw - Math.toRadians(maid.yBodyRot);
        double extent = radius(maid) * Math.hypot(1.55*Math.sin(bearing), .98*Math.cos(bearing));
        return maid.position().add(-Math.sin(yaw)*extent, .004*SackPhysics.restHeight(maid)/1.5, Math.cos(yaw)*extent);
    }
    private static Body body(EntityMaid maid, double time) {
        var pose = SackPhysics.of(maid);
        double angle = Math.toRadians(pose.angle(time));
        double yaw = Math.toRadians(angle == 0 ? maid.yBodyRot : pose.yaw(time));
        Vec3 forward = new Vec3(-Math.sin(yaw),0,Math.cos(yaw));
        Vec3 across = new Vec3(forward.z,0,-forward.x);
        double sin = Math.sin(angle), cos = Math.cos(angle);
        Vec3 along = new Vec3(forward.x*sin,cos,forward.z*sin);
        Vec3 depth = new Vec3(forward.x*cos,-sin,forward.z*cos);
        Vec3 support = support(maid,time);
        double lever = support.subtract(maid.position()).dot(forward);
        Vec3 base = angle == 0 ? maid.position() : support.subtract(depth.scale(lever));
        boolean open = MaidSackState.of(maid).open();
        double length = SackPhysics.restHeight(maid) * (open ? .77 : 1.05);
        if (maid.isInSittingPose()) length *= open ? .65 : .75;
        return new Body(base,along,across,depth,length,radius(maid));
    }

    public static AABB bounds(EntityMaid maid, double time) {
        Body b = body(maid,time);
        AABB line = new AABB(b.base,b.world(0,b.length,0));
        return line.inflate(b.radius*1.42,b.radius*1.12,b.radius*1.42).minmax(maid.getBoundingBox());
    }

    /** 保存壳体上的材料坐标，站立、倾倒和横卧时均使用原命中点。 */
    public static Vec3 localContact(EntityMaid maid, double time, Vec3 point) {
        return body(maid, time).local(point);
    }

    public static Vec3 worldContact(EntityMaid maid, double time, Vec3 local) {
        return body(maid, time).world(local.x, local.y, local.z);
    }

    /** 首先核对定向截面，排除斜放麻袋的轴对齐包围盒角落；允许跨越一刻的真实扫掠。 */
    public static boolean touches(EntityMaid maid, AABB before, AABB now, double time) {
        Body b = body(maid,time);
        Vec3 start = b.local(before.getCenter()), end = b.local(now.getCenter());
        double half = Math.max(now.getXsize(),now.getZsize())*.5;
        double vertical = now.getYsize()*.5;
        AABB volume = b.box(0,1,1.27).inflate(half+.016,
                half + Math.abs(b.along.y)*vertical, half + Math.abs(b.depth.y)*vertical);
        return volume.contains(start) || volume.contains(end) || volume.clip(start,end).isPresent();
    }

    public static Hit pick(Player player, float partial, double reach) {
        Vec3 eye = player.getEyePosition(partial), direction = player.getViewVector(partial);
        Vec3 end = eye.add(direction.scale(reach));
        var level = player.level();
        var block = level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        double best = block.getType() == HitResult.Type.MISS ? reach+.00001 : eye.distanceTo(block.getLocation());
        var candidates = level.getEntities(player,new AABB(eye,end).inflate(4),e->e.isPickable() && !e.isSpectator());
        // 先求实体遮挡，避免点击穿过前景女仆或其他生物。
        for (Entity entity : candidates) {
            if (entity instanceof EntityMaid other && MaidSackState.of(other).active()) continue;
            AABB box = entity.getBoundingBox();
            if (box.contains(eye)) return null;
            best = Math.min(best,Body.segment(box,eye,end));
        }
        Hit winner = null;
        for (Entity entity : candidates) {
            if (!(entity instanceof EntityMaid maid) || !MaidSackState.of(maid).active()
                    || !maid.isAlive() || maid.isInvisible()) continue;
            Body shape = body(maid,level.getGameTime()+partial);
            double distance = shape.distance(eye,end,reach);
            if (distance >= best) continue;
            best = distance;
            winner = new Hit(maid,eye.add(direction.scale(distance)),shape.world(0,shape.length*.54,0),distance);
        }
        return winner;
    }
}

