package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay.Joint;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Arrays;

public final class ImpactJointCheck {
    public static void main(String[] args) {
        var bone = new Bone();
        var frame = bone.frame;
        float[] expected = bone.values.clone();
        frame.capture();
        require(frame.valid());
        frame.rotate(.25f, .5f, -.1f, true);
        require(frame.changed() && !frame.overwritten());
        bone.values[Joint.RX] = .6f;
        require(frame.overwritten());
        frame.rememberFinal();
        require(!frame.overwritten());
        // 其他模组后写的无关位移和隐藏比例不能在回滚时丢失。
        expected[Joint.SY] = bone.values[Joint.SY] = .5f;
        expected[Joint.Y] = bone.values[Joint.Y] = 13f;
        require(frame.restore(true) && Arrays.equals(expected, bone.values) && !frame.changed());

        frame.capture();
        frame.turnInParent(new Vector3f(0, 1, 0), .4f);
        frame.shiftInParent(new Vector3f(.2f, .4f, -.1f));
        frame.articulation(new Quaternionf().rotationZ(.4f), .4f);
        frame.arc(new Quaternionf().rotationX(.25f), .5f, new Vector3f(0, .2f, 0));
        require(frame.changed() && frame.restore(true) && Arrays.equals(expected, bone.values));
        require(frame.restore(true) && Arrays.equals(expected, bone.values));
        bone.values[Joint.SX] = 0;
        frame.capture();
        frame.rotate(.5f, .5f, true);
        require(!frame.valid() && !frame.changed());
        System.out.println("通过父级坐标旋转、关节叠加、通道回滚和不可见分支检查");
    }

    private static final class Bone extends Joint {
        final float[] values = {.1f, .3f, .5f, .7f, .9f, .11f, 1, 1, 1};

        Bone() {
            super("Head");
        }

        @Override
        protected void parentRotation(Quaternionf out) {
            out.rotationY(.8f);
        }

        @Override
        protected float read(int axis) {
            return values[axis];
        }

        @Override
        protected void write(int axis, float value) {
            values[axis] = value;
        }
    }

    private static void require(boolean value) {
        if (!value) throw new AssertionError("关节写入或还原不符合预期");
    }
}
