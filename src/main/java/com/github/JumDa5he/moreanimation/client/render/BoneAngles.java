package com.github.JumDa5he.moreanimation.client.render;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 把关节旋转还原为模型使用的 ZYX 欧拉角。与矩阵的 rotateZYX 对应，避免复合转向时串轴。 */
public final class BoneAngles {
    private BoneAngles() {}

    public static Vector3f zyx(Quaternionf q, Vector3f out) {
        return near(q, null, out);
    }

    /** 传入原姿时选最接近它的等价角，跨越正负半圈不跳边。原姿与输出允许是同一个向量。 */
    public static Vector3f near(Quaternionf q, Vector3f base, Vector3f out) {
        double i = q.x, j = q.y, k = q.z, w = q.w;
        double xx = i * i, yy = j * j, zz = k * k, ww = w * w;
        double m00 = ww + xx - yy - zz, m10 = 2 * (i * j + w * k);
        double sin = 2 * (w * j - k * i), cos = Math.sqrt(m00 * m00 + m10 * m10);
        double x, y = Math.atan2(sin, cos), z;
        if (cos < 1e-6) {
            // 竖直时只有两个角的组合可观测，保留原姿的 X，余量交给 Z。
            x = base == null ? 0 : base.x;
            z = Math.atan2(2 * (w * k - i * j), ww - xx + yy - zz) + Math.copySign(1, sin) * x;
        } else {
            x = Math.atan2(2 * (w * i + j * k), ww - xx - yy + zz);
            z = Math.atan2(m10, m00);
        }
        if (base == null) return out.set((float) x, (float) y, (float) z);
        double dx = wrap(x - base.x), dy = wrap(y - base.y), dz = wrap(z - base.z);
        double ex = wrap(x + Math.PI - base.x), ey = wrap(Math.PI - y - base.y), ez = wrap(z + Math.PI - base.z);
        if (ex * ex + ey * ey + ez * ez < dx * dx + dy * dy + dz * dz) {
            dx = ex;
            dy = ey;
            dz = ez;
        }
        return out.set((float) (base.x + dx), (float) (base.y + dy), (float) (base.z + dz));
    }

    private static double wrap(double v) {
        return v - 2 * Math.PI * Math.rint(v / (2 * Math.PI));
    }
}
