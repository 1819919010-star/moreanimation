package com.github.JumDa5he.moreanimation.sack.client;

import com.github.JumDa5he.moreanimation.collision.client.CollisionForceState;
import com.github.JumDa5he.moreanimation.sack.SackConfig;
import com.github.JumDa5he.moreanimation.sack.SackPhysics;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 模型与麻袋在同一支撑边上转动。缓存只存局部尺寸和姿态，不持有实体或世界。 */
final class SackPoseSpace {
    private final Quaternionf shape = new Quaternionf(), turn = new Quaternionf();
    private final Vector3f up = new Vector3f(), direction = new Vector3f(), support = new Vector3f();
    private float x, z, base, width, height, depth;
    private boolean measured, open, sitting;
    private String model;
    private float lastX = Float.NaN, lastZ, lastAngle;

    void fit(boolean open, float x, float z, float base, float width, float height, float depth, Quaternionf orientation) {
        if (this.open != open || !shape.equals(orientation, .0001f) || Math.abs(this.height-height) > .0001f
                || Math.abs(this.width-width) > .0001f || Math.abs(this.depth-depth) > .0001f) lastX = Float.NaN;
        this.open = open;
        this.x = x;
        this.z = z;
        this.base = base;
        this.width = width;
        this.height = height;
        this.depth = depth;
        shape.set(orientation);
        measured = true;
    }

    void apply(EntityMaid maid, boolean opened, float partial, PoseStack stack) {
        String id = maid.isYsmModel() ? maid.getYsmModelId() : maid.getModelId();
        boolean seated = maid.isMaidInSittingPose() || maid.isInSittingPose();
        if (!measured || opened != open || seated != sitting || !java.util.Objects.equals(id, model)) {
            model = id;
            sitting = seated;
            float h = SackPhysics.restHeight(maid);
            float unit = h / 1.5f;
            float size = SackConfig.SCALE.get().floatValue();
            float r = Mth.clamp(Math.max(.34f * unit, SackPhysics.restWidth(maid) * .58f), .12f, 1.8f) * size;
            float length = Math.max(.13f, h * (seated ? .48f : .76f) + (opened ? 0 : .45f * unit * size));
            fit(opened, 0, 0, .004f * unit, r, length, .86f*r,
                    turn.rotationY(-Mth.rotLerp(partial, maid.yBodyRotO, maid.yBodyRot) * Mth.DEG_TO_RAD));
        }
        double time = maid.level().getGameTime() + (double)partial;
        var state = SackPhysics.of(maid);
        float fall = (float)state.angle(time) * Mth.DEG_TO_RAD;
        var spring = SackConfig.EXTERNAL_IMPACT.get() ? CollisionForceState.sample(maid, partial) : null;
        if (fall == 0 && spring == null) return;
        float azimuth = (float)state.yaw(time) * Mth.DEG_TO_RAD;
        float dx = -Mth.sin(azimuth)*fall, dz = Mth.cos(azimuth)*fall;
        if (spring != null) {
            float yaw = Mth.rotLerp(partial, maid.yBodyRotO, maid.yBodyRot) * Mth.DEG_TO_RAD;
            float gain = 1 - .85f * Mth.sin(fall);
            float r = spring.right() + spring.hipRight() / Math.max(.25f,height);
            float f = spring.forward() + spring.hipForward() / Math.max(.25f,height);
            dx += gain * (-Mth.cos(yaw)*r - Mth.sin(yaw)*f);
            dz += gain * (-Mth.sin(yaw)*r + Mth.cos(yaw)*f);
        }
        float length = (float)Math.hypot(dx,dz);
        if (length < .0001f) return;
        dx /= length;
        dz /= length;
        float angle = Math.min(89 * Mth.DEG_TO_RAD, length);
        float cos = Mth.cos(angle), sin = Mth.sin(angle);
        if (dx != lastX || dz != lastZ || angle != lastAngle) {
            shape.transformInverseUnit(0, 1, 0, up);
            shape.transformInverseUnit(dx, 0, dz, direction);
            SackMesh.support(open, up, direction, width, height, depth, cos, sin, support);
            lastX = dx;
            lastZ = dz;
            lastAngle = angle;
        }
        float slide = support.x * (1 - cos);
        stack.translate(x + dx*slide, support.y + base*(1 - cos), z + dz*slide);
        stack.mulPose(turn.rotationAxis(angle, dz, 0, -dx));
        stack.translate(-x, 0, -z);
    }
}
