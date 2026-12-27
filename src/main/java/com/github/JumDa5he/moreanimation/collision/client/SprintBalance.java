package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import net.minecraft.util.Mth;

/** 疾跑额外冲量使用阻尼弹簧的解析解，肩峰先到，头与骨盆延迟响应。 */
final class SprintBalance {
    private final CollisionImpactPacket impact;
    SprintBalance(CollisionImpactPacket impact) { this.impact = impact; }

    private static double spring(double seconds,double hz,double damping) {
        if (seconds <= 0 || seconds > 1.7) return 0;
        double d = Math.sqrt(1-damping*damping), u = seconds*2*Math.PI*hz;
        return Math.exp(damping*Math.acos(damping)/d-damping*u)*Math.sin(d*u)/d;
    }
    private static double smooth(double v) { v=Mth.clamp(v,0,1); return v*v*(3-2*v); }

    double shoulder(long tick,FootTravel feet) {
        double time=(tick-impact.tick())*.05;
        double carry=0;
        if (feet!=null && feet.session==null && tick>=impact.tick() && impact.stride()>.1f)
            carry=.39*smooth((time-.14)/.20)*(1-smooth((feet.distance()/impact.stride()-1.12)/.88))*feet.weight();
        return .60*spring(time,1.24,.85)+carry;
    }
    private static float bounded(double value,double maximumDegrees) {
        double limit = Math.toRadians(maximumDegrees);
        return (float)Mth.clamp(value,-limit,limit);
    }
    CollisionForceState.Pose add(CollisionForceState.Pose base, long tick, float yaw, double rollLimit, double pitchLimit,
                                 double headLimit, double armLimit,FootTravel feet) {
        double time=(tick-impact.tick())*.05;
        if (time<=0 || time>1.7) return base;
        var hit=impact.inBasis(yaw);
        double r=hit.right()*hit.strength(), f=hit.forward()*hit.strength();
        double shoulder=shoulder(tick,feet);
        double head=-.45*spring(time,.98,.85);
        double hip=.030*spring(time-.075,.98,.90)+.018*shoulder;
        float arm=(float)(armLimit*.43*spring(time,1.38,.82));
        var a=base.arms();
        var arms=new CollisionArmBalance.Frame(a.leftLift()+arm*(float)Math.max(0,-f*.67+r*.48),
                a.leftSpread()+arm*(float)(.60+.35*Math.max(0,-r)),a.rightLift()+arm*(float)Math.max(0,-f*.67-r*.48),
                a.rightSpread()+arm*(float)(.60+.35*Math.max(0,r)));
        return new CollisionForceState.Pose(bounded(base.right()+r*rollLimit*shoulder,47),
                bounded(base.forward()+f*pitchLimit*shoulder,44),bounded(base.headRight()+r*headLimit*head,18),
                bounded(base.headForward()+f*headLimit*head,18),arms,base.offsetRight(),base.offsetForward(),
                base.twist(),base.headTwist(),(float)(base.hipRight()+r*hip),(float)(base.hipForward()+f*hip));
    }
    boolean done(long tick) {return tick-impact.tick()>34;}
}
