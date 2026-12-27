package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.Random;

/** 用本体定位器验证只计算位置的逐关节变换，覆盖镜像、非均匀缩放、零旋转和长父链。 */
public final class StandingHandMatrixCheck {
    private record Bone(float getRotationX, float getRotationY, float getRotationZ,
                        float getPositionX, float getPositionY, float getPositionZ,
                        float getScaleX, float getScaleY, float getScaleZ,
                        float getPivotX, float getPivotY, float getPivotZ) implements ILocationBone {
    }

    public static void main(String[] args) {
        var random = new Random(231);
        var tmp = new Quaternionf();
        var actual = new Matrix4f();
        var expected = new PoseStack();
        for (int i = 0; i < 16384; i++) {
            if ((i & 15) == 0) {
                expected.setIdentity();
                expected.translate(random.nextFloat(), 0, random.nextFloat());
                expected.mulPose(tmp.rotationX(random.nextFloat()));
                actual.set(expected.last().pose());
            }
            float angle = i % 5 == 0 ? 0 : 2;
            var bone = new Bone(angle * random.nextFloat(), -angle * random.nextFloat(), angle * random.nextFloat(),
                    random.nextFloat(), -random.nextFloat(), random.nextFloat(),
                    i % 7 == 0 ? -1 : 1, i % 13 == 0 ? 1.25f : 1, i % 9 == 0 ? .5f : 1,
                    random.nextFloat() * -18, random.nextFloat() * 30, random.nextFloat() * 5);
            RenderUtils.prepMatrixForBone(expected, bone);
            StandingHandPose.append(actual, bone, tmp);
            if (!expected.last().pose().equals(actual, 0) || !actual.isFinite())
                throw new AssertionError("牵手位置矩阵与本体不同 " + i);
        }
        System.out.println("牵手的 16384 次关节变换与本体逐元素一致。");
    }
}
