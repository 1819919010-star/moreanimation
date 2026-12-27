package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.IBone;

/**
 * 只写回所属通道，避免覆盖其他控制器的缩放或位移。
 */
record GeckoBoneValues(IBone bone, int mask, float rx, float ry, float rz,
                       float x, float y, float z, float sx, float sy, float sz) {
    GeckoBoneValues(IBone bone, int mask) {
        this(bone, mask, bone.getRotationX(), bone.getRotationY(), bone.getRotationZ(),
                bone.getPositionX(), bone.getPositionY(), bone.getPositionZ(),
                bone.getScaleX(), bone.getScaleY(), bone.getScaleZ());
    }

    void apply() {
        apply(mask);
    }

    int changed(int allowed) {
        int changed = 0;
        if (bone.getRotationX() != rx || bone.getRotationY() != ry || bone.getRotationZ() != rz)
            changed |= ProtectedExpressionBones.ROTATION;
        if (bone.getPositionX() != x || bone.getPositionY() != y || bone.getPositionZ() != z)
            changed |= ProtectedExpressionBones.POSITION;
        if (bone.getScaleX() != sx || bone.getScaleY() != sy || bone.getScaleZ() != sz)
            changed |= ProtectedExpressionBones.SCALE;
        return changed & mask & allowed;
    }

    void apply(int allowed) {
        int mask = this.mask & allowed;
        if ((mask & ProtectedExpressionBones.ROTATION) != 0) {
            bone.setRotationX(rx);
            bone.setRotationY(ry);
            bone.setRotationZ(rz);
        }
        if ((mask & ProtectedExpressionBones.POSITION) != 0) {
            bone.setPositionX(x);
            bone.setPositionY(y);
            bone.setPositionZ(z);
        }
        if ((mask & ProtectedExpressionBones.SCALE) != 0) {
            bone.setScaleX(sx);
            bone.setScaleY(sy);
            bone.setScaleZ(sz);
        }
    }
}
