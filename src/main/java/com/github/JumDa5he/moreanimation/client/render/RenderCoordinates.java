package com.github.JumDa5he.moreanimation.client.render;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * 1.21 的实体矩阵只平移相机原点。视角旋转由全局 ModelView 完成，不能在这里再次逆转。
 */
public final class RenderCoordinates {
    private RenderCoordinates() {
    }

    public static Vec3 world(Vec3 camera, Vector3f rendered) {
        return camera.add(rendered.x, rendered.y, rendered.z);
    }

    public static Vector3f rendered(Vec3 camera, Vec3 world) {
        return rendered(camera, world, new Vector3f());
    }

    public static Vector3f rendered(Vec3 camera, Vec3 world, Vector3f output) {
        return output.set((float) (world.x - camera.x), (float) (world.y - camera.y), (float) (world.z - camera.z));
    }

    public static boolean relative(Vec3 camera, Matrix4fc model, Vec3 origin, Matrix4f output) {
        // 大坐标处先以双精度计算原点差，最后才写回浮点矩阵。
        output.set(model);
        output.m30((float) (camera.x - origin.x + output.m30()));
        output.m31((float) (camera.y - origin.y + output.m31()));
        output.m32((float) (camera.z - origin.z + output.m32()));
        float determinant = output.determinant3x3();
        return output.isFinite() && Float.isFinite(determinant) && Math.abs(determinant) > 1.e-7f;
    }
}
