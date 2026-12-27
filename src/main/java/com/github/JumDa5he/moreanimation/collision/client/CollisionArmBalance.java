package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.CollisionSpring;

/** 左右上臂各自有抬臂与外展两个自由度，接触侧偏向护身，另一侧偏向张开。 */
public final class CollisionArmBalance {
    public record Frame(float leftLift, float leftSpread, float rightLift, float rightSpread) {
        static final Frame REST = new Frame(0, 0, 0, 0);

        Frame mix(Frame next, float t) {
            return new Frame(leftLift + (next.leftLift-leftLift)*t, leftSpread + (next.leftSpread-leftSpread)*t,
                    rightLift + (next.rightLift-rightLift)*t, rightSpread + (next.rightSpread-rightSpread)*t);
        }
    }

    private final Side left, right;

    public CollisionArmBalance(long start, double limit) {
        left = new Side(start, limit, 1.55, .81);
        right = new Side(start, limit, 1.51, .83);
    }

    public void impact(long tick, double x, double z, double strength, double torqueX, double torqueY, double torqueZ) {
        left.impact(tick, x, z, strength, torqueX, torqueY, torqueZ);
        right.impact(tick, -x, z, strength, torqueX, -torqueY, -torqueZ);
    }

    void drive(long tick,double right,double forward,double gain){
        left.drive(tick,right,forward,gain);
        this.right.drive(tick,-right,forward,gain);
    }

    private static final class Side {
        final CollisionSpring.Timeline lift, spread;
        double targetLift, targetSpread;
        final double limit;

        Side(long start, double limit, double frequency, double damping) {
            this.limit = limit;
            lift = new CollisionSpring.Timeline(start, limit, 2*Math.PI*frequency, damping);
            spread = new CollisionSpring.Timeline(start, limit, 2*Math.PI*frequency*.94, damping);
        }

        void impact(long t, double lateral, double forward, double strength, double tx, double twist, double roll) {
            double near = Math.max(0, lateral), far = Math.max(0, -lateral);
            double frontal = Math.max(0, -forward), rear = Math.max(0, forward);
            double raise = strength*(.82*near + .24*far + .92*frontal + .37*rear) + .30*tx - .30*roll + .25*twist;
            double open = strength*(.40*near + .76*far + .26*frontal + .63*rear) + .26*roll - .20*twist;
            raise = Math.max(0, raise);
            open = Math.max(0, open);
            double length = Math.max(1, Math.hypot(raise, open));
            targetLift = limit * raise / length;
            targetSpread = limit * open / length;
            lift.impulseAt(t, raise / length);
            spread.impulseAt(t, open / length);
        }

        void drive(long tick,double lateral,double forward,double gain){
            double near=Math.max(0,lateral),far=Math.max(0,-lateral);
            double frontal=Math.max(0,-forward),rear=Math.max(0,forward);
            lift.driveAt(tick,gain*(.82*near+.24*far+.92*frontal+.37*rear));
            spread.driveAt(tick,gain*(.40*near+.76*far+.26*frontal+.63*rear));
        }

        void sample(long t) { lift.sampleThrough(t); spread.sampleThrough(t); }
    }

    public void advance(long tick) { left.sample(tick); right.sample(tick); }
    public Frame frame(boolean previous) {
        if (previous) return new Frame((float)left.lift.previous(), (float)left.spread.previous(),
                (float)right.lift.previous(), (float)right.spread.previous());
        return new Frame((float)left.lift.current(), (float)left.spread.current(),
                (float)right.lift.current(), (float)right.spread.current());
    }
    public boolean resting() { return left.lift.resting() && left.spread.resting() && right.lift.resting() && right.spread.resting(); }

    public String debug() {
        return String.format(java.util.Locale.ROOT,
                "手臂 左/右 抬·展目标 %.1f/%.1f · %.1f/%.1f°  角速 %.0f/%.0f · %.0f/%.0f°/s",
                Math.toDegrees(left.targetLift), Math.toDegrees(left.targetSpread), Math.toDegrees(right.targetLift),
                Math.toDegrees(right.targetSpread), Math.toDegrees(left.lift.velocity()), Math.toDegrees(left.spread.velocity()),
                Math.toDegrees(right.lift.velocity()), Math.toDegrees(right.spread.velocity()));
    }
}
