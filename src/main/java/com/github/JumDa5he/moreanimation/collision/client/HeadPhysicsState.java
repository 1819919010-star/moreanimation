package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.collision.CollisionSpring;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Locale;

/**
 * 三个角速度冲量在服务端事件时刻注入，显示端只插值同一份物理解。
 */
public final class HeadPhysicsState {
    private final CollisionSpring.Timeline pitch, roll, yaw;
    private CollisionSpring.Timeline heldPitch, heldRoll, heldYaw;
    private double wantedPitch, wantedRoll, wantedYaw;
    final Vector3f submitted = new Vector3f();
    private boolean submittedValid;
    private String neckBone = "", headBone = "", channels = "";
    private float neckShare, headShare;
    final Vector3f measuredNeck = new Vector3f(), measuredHead = new Vector3f();
    float measuredArc;
    private double cosine = 1, sine, clearance = 1;

    HeadPhysicsState(long tick) {
        pitch = axis(tick, LocalImpactResolver.NECK_PITCH);
        roll = axis(tick, LocalImpactResolver.NECK_ROLL);
        yaw = axis(tick, LocalImpactResolver.NECK_YAW);
    }

    private static CollisionSpring.Timeline axis(long tick, LocalImpactResolver.Axis p) {
        double lower = Math.toRadians(p.lower()), upper = Math.toRadians(p.upper());
        return new CollisionSpring.Timeline(tick, Math.max(-lower, upper), 2 * Math.PI * p.hz(), p.damping(),
                lower, upper, Math.toRadians(p.speed()));
    }

    void impulse(CollisionImpactPacket hit, double weight) {
        // 局部右、上、前为左手基。俯仰与侧弯吸收实际颈力矩，水平扭转只取绕上轴的余量。
        double linear = weight * hit.strength() * LocalImpactResolver.NECK_PRESSURE;
        double moment = weight * LocalImpactResolver.NECK_LEVER_GAIN;
        double flexion = weight * (hit.forward() * hit.strength() * LocalImpactResolver.NECK_PITCH_PRESSURE
                - hit.torqueRight() * LocalImpactResolver.NECK_PITCH_LEVER);
        var p = LocalImpactResolver.NECK_PITCH;
        if (flexion > 0) flexion *= p.upper() / -p.lower();
        pitch.impulseAt(hit.tick(), flexion);
        roll.impulseAt(hit.tick(), hit.right() * linear + hit.torqueForward() * moment);
        yaw.impulseAt(hit.tick(), hit.torqueUp() * weight * LocalImpactResolver.NECK_TWIST_GAIN);
    }

    private static CollisionSpring.Timeline heldAxis(long tick, double extent) {
        return new CollisionSpring.Timeline(tick, Math.toRadians(extent), 2 * Math.PI * 2.45, .72);
    }

    void driveGrip(long tick, GripArticulation grip) {
        if (heldPitch == null) {
            heldPitch = heldAxis(tick, 39);
            heldRoll = heldAxis(tick, 37);
            heldYaw = heldAxis(tick, 11);
        }
        wantedPitch = grip.headPitch;
        wantedRoll = grip.headRoll;
        wantedYaw = grip.headYaw;
        heldPitch.driveAt(tick, wantedPitch / 36);
        heldRoll.driveAt(tick, wantedRoll / 35);
        heldYaw.driveAt(tick, wantedYaw / 11);
    }

    void advance(long tick) {
        pitch.sampleThrough(tick);
        roll.sampleThrough(tick);
        yaw.sampleThrough(tick);
        if (heldPitch != null) {
            heldPitch.sampleThrough(tick);
            heldRoll.sampleThrough(tick);
            heldYaw.sampleThrough(tick);
        }
    }

    void changeBasis(long tick, double c, double s) {
        roll.rotateBasis(pitch, tick, c, s);
    }

    void orientation(double cosine, double sine, double clearance) {
        this.cosine = cosine;
        this.sine = sine;
        this.clearance = clearance;
    }

    boolean resting() {
        return pitch.resting() && roll.resting() && yaw.resting()
                && (heldPitch == null || heldPitch.resting() && heldRoll.resting() && heldYaw.resting());
    }

    private double pitch(double r, double p) {
        return clamp(r * sine + p * cosine, LocalImpactResolver.NECK_PITCH) * clearance;
    }

    private double roll(double r, double p) {
        return clamp(r * cosine - p * sine, LocalImpactResolver.NECK_ROLL) * clearance;
    }

    private static double clamp(double radians, LocalImpactResolver.Axis channel) {
        return Math.max(Math.toRadians(channel.lower()), Math.min(Math.toRadians(channel.upper()), radians));
    }

    private double held(CollisionSpring.Timeline axis, boolean prior) {
        return axis == null ? 0 : (prior ? axis.previous() : axis.current()) * clearance;
    }

    private void rotation(Quaternionf out, double r, double p, double y, float pitchSign, float yawSign, boolean prior) {
        double x = pitch(r, p) + held(heldPitch, prior), z = roll(r, p) + held(heldRoll, prior);
        double twist = y * clearance + held(heldYaw, prior);
        double magnitude = Math.sqrt(x * x + z * z + twist * twist);
        float gain = (float) (magnitude > Math.toRadians(42) ? Math.toRadians(42) / magnitude : 1);
        out.rotationZYX((float) -z * gain, (float) twist * yawSign * gain, (float) x * pitchSign * gain);
    }

    void interpolate(float partial, float pitchSign, float yawSign, Quaternionf out, Quaternionf next) {
        rotation(out, roll.previous(), pitch.previous(), yaw.previous(), pitchSign, yawSign, true);
        rotation(next, roll.current(), pitch.current(), yaw.current(), pitchSign, yawSign, false);
        out.slerp(next, Math.max(0, Math.min(1, partial))).normalize();
    }

    void applied(String neck, String head, float proximal, float distal, String appliedChannels) {
        neckBone = neck;
        headBone = head;
        neckShare = proximal;
        headShare = distal;
        channels = appliedChannels;
    }

    public record Debug(float pitch, float roll, float yaw, float pitchSpeed, float rollSpeed, float yawSpeed,
                        String neckBone, String headBone, float neckShare, float headShare, String channels,
                        String neckOffset, String headOffset) {
    }

    private static float degrees(double value) {
        return (float) Math.toDegrees(value);
    }

    private static String measured(Vector3f v) {
        return String.format(Locale.ROOT, "X %.1f° / Y %.1f° / Z %.1f°", degrees(v.x), degrees(v.y), degrees(v.z));
    }

    void measured(boolean valid) {
        submittedValid = valid;
    }

    String gripAngles() {
        return String.format(Locale.ROOT, "%.1f / %.1f / %.1f° → %s",
                wantedPitch, wantedRoll, wantedYaw, submittedValid ?
                        String.format(Locale.ROOT, "%.1f / %.1f / %.1f°", degrees(submitted.x), degrees(submitted.z), degrees(submitted.y)) : "—");
    }

    Debug debug() {
        return new Debug(degrees(pitch(roll.current(), pitch.current()) + held(heldPitch, false)), degrees(roll(roll.current(), pitch.current()) + held(heldRoll, false)),
                degrees(yaw.current() * clearance + held(heldYaw, false)), degrees((roll.velocity() * sine + pitch.velocity() * cosine + (heldPitch == null ? 0 : heldPitch.velocity())) * clearance),
                degrees((roll.velocity() * cosine - pitch.velocity() * sine + (heldRoll == null ? 0 : heldRoll.velocity())) * clearance),
                degrees((yaw.velocity() + (heldYaw == null ? 0 : heldYaw.velocity())) * clearance),
                neckBone, headBone, neckShare, headShare, channels,
                "虚拟颈".equals(neckBone) ? String.format(Locale.ROOT, "弧移 %.3f 模型像素", measuredArc) : measured(measuredNeck),
                measured(measuredHead));
    }
}
