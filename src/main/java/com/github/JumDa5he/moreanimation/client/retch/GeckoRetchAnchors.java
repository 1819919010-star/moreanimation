package com.github.JumDa5he.moreanimation.client.retch;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 沿当前最终嘴部父链只读采样，和泪痕共用世界坐标转换入口。
 */
public final class GeckoRetchAnchors {
    private record Cached(Object revision, RetchMouthGeometry.Profile profile) {
    }

    private static final Map<AnimatedGeoModel, Cached> CACHE = new WeakHashMap<>();
    private static final PoseStack WORK = new PoseStack();
    private static final Matrix4f HEAD = new Matrix4f();

    private GeckoRetchAnchors() {
    }

    public static void clear() {
        CACHE.clear();
    }

    public static void capture(EntityMaid maid, AnimatedGeoModel model, Object texture,
                               PoseStack rendered, MultiBufferSource buffers, int light) {
        if (maid.isYsmModel() || !RetchClient.accepts(maid, buffers)) return;
        if (model == null) {
            RetchClient.invalidate(maid, "tlm");
            return;
        }
        Cached cached = CACHE.get(model);
        if (cached == null || cached.revision() != model.geoModel()) {
            cached = new Cached(model.geoModel(), RetchMouthGeometry.inspect(RetchMouthGeometry.shapes(model)));
            if (CACHE.size() >= 128) CACHE.clear();
            CACHE.put(model, cached);
        }
        var profile = cached.profile();
        if (profile == null) {
            RetchClient.invalidate(maid, "tlm");
            return;
        }
        WORK.last().pose().set(rendered.last().pose());
        WORK.last().normal().set(rendered.last().normal());
        boolean headSeen = false;
        for (String name : profile.chain()) {
            var bone = model.bones().get(name);
            if (bone == null || !positive(bone.getScaleX(), bone.getScaleY(), bone.getScaleZ())
                    || !name.equals(profile.mouth()) && bone.childBonesAreHiddenToo()
                    || (name.equals(profile.head()) || name.equals(profile.mouth())) && (bone.isHidden() || bone.cubesAreHidden())) {
                RetchClient.invalidate(maid, "tlm");
                return;
            }
            RenderUtils.prepMatrixForBone(WORK, bone);
            if (name.equals(profile.head())) {
                HEAD.set(WORK.last().pose());
                headSeen = true;
            }
        }
        var mouth = model.bones().get(profile.mouth());
        float opening = Mth.clamp(mouth.getScaleY() / 1.02f, 0, 1);
        var point = RetchMouthGeometry.mouthWorld(profile, WORK.last().pose());
        if (!headSeen || point == null || opening <= .02f || RetchMouthGeometry.headBlocks(profile, HEAD, point)) {
            RetchClient.invalidate(maid, "tlm");
            return;
        }
        RetchClient.capture(maid, "tlm", model, model.geoModel(), texture, point,
                RetchMouthGeometry.mouthSide(profile, HEAD, WORK.last().pose()), opening, light);
    }

    public static boolean positive(float x, float y, float z) {
        return Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z) && x > 1e-4f && y > 1e-4f && z > 1e-4f;
    }
}
