package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.client.render.RenderCoordinates;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * 骨架与玩家两端使用本次绘制实际传入的同一个相机原点。
 */
public final class StandingHandRenderSpace {
    private StandingHandRenderSpace() {
    }

    public static boolean modelRelativeToWorld(Matrix4fc model, Vec3 origin, Matrix4f output) {
        return EffectRenderContext.modelRelativeToWorld(model, origin, output);
    }

    public static boolean worldPass() {
        return EffectRenderContext.worldPass();
    }

    public static Vec3 world(Vector3f rendered) {
        return EffectRenderContext.world(rendered);
    }

    public static Vector3f rendered(Vec3 world) {
        return EffectRenderContext.rendered(world);
    }

    static Vector3f rendered(Vec3 world, Vector3f output) {
        return RenderCoordinates.rendered(EffectRenderContext.camera(), world, output);
    }
}
