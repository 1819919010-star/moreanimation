package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.compat.event.TailStepEvent;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** 按世界距离求压痕补偿。每个拾取槽只在第一次踩实后借用这组矩阵和向量。 */
final class TailPin {
    // 最远选取第三节作为压痕，不越过同一条尾链的首节。
    static final int MAX_SEGMENTS = 3;
    private final Matrix4f inverse = new Matrix4f();
    private final Vector3f[] offsets = {new Vector3f(), new Vector3f(), new Vector3f()};

    Vector3f offset(int index) {
        return offsets[index];
    }

    int plan(BoneHitPose contact, Matrix4f root, Vec3 shift, double radius, int linked, boolean turning) {
        double d = shift.lengthSqr();
        if (!(d >= 1.e-8 && d <= TailStepEvent.CONTACT_RANGE * TailStepEvent.CONTACT_RANGE)) return 0;
        int count = 1;
        float parentShare = 0;
        // 小幅摆尾仍只修正压痕。超过一节厚度时逐渐分摊，避免大酒狐摆过旧阈值后整条尾巴弹离脚底。
        if (!turning && linked > 1) {
            double width = Math.max(.04, radius);
            if (d > width * width) {
                count = Math.min(linked, MAX_SEGMENTS);
                double t = Math.min(1, Math.sqrt(d) / width - 1);
                parentShare = (float) (t * t * (3 - 2 * t) / count);
            }
        }
        // 先求完所有局部增量，再写角色骨骼。父骨的旋转、镜像与压扁比例都包含在逆矩阵里。
        int limit = turning ? 48 : 32;
        var pose = contact;
        for (int i = 0; i < count; i++) {
            if (pose == null) return 0;
            float weight = i == 0 ? 1 - (count - 1) * parentShare : parentShare;
            var delta = offsets[i].set((float) shift.x, (float) shift.y, (float) shift.z).mul(weight);
            pose.offsetInParent(root, delta, inverse);
            if (!delta.isFinite() || delta.lengthSquared() > limit * limit) return 0;
            pose = pose.parent;
        }
        return count;
    }
}
