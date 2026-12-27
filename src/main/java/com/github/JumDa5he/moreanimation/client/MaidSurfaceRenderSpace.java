package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * 表面拾取和特效采样必须沿用本次实体绘制的相机原点。
 */
public final class MaidSurfaceRenderSpace {
    private MaidSurfaceRenderSpace() {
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
}
