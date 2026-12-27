package com.github.JumDa5he.moreanimation.client.tears;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.*;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;

public final class GeckoTearAnchors {
    private static final PoseStack WORK = new PoseStack();

    public static void capture(EntityMaid maid, AnimatedGeoModel model, Object texture, PoseStack rendered, MultiBufferSource buffers, int light) {
        com.github.JumDa5he.moreanimation.client.retch.GeckoRetchAnchors.capture(maid, model, texture, rendered, buffers, light);
        boolean tears = LocalTears.accepts(maid, buffers);
        boolean cake = !maid.isYsmModel() && com.github.JumDa5he.moreanimation.facecake.FaceCakeRenderer.accepts(maid, buffers);
        if ((!tears && !cake) || model == null) return;
        var chain = TearProfile.headChain(model);
        var geometry = TearProfile.geckoGeometry(model);
        var profile = geometry.tears();
        var face = geometry.face();
        var key = tears ? new LocalTears.ModelKey("tlm", model, texture, model.geoModel()) : null;
        String head = profile != null ? profile.head() : face != null ? face.head() : "";
        boolean valid = !chain.isEmpty() && !head.isEmpty(), cakeScales = true;
        PoseStack stack = WORK;
        stack.last().pose().set(rendered.last().pose());
        stack.last().normal().set(rendered.last().normal());
        for (var b : chain) {
            if (Math.abs(b.getScaleX() * b.getScaleY() * b.getScaleZ()) < 1e-8f || b.childBonesAreHiddenToo()
                    || b.getName().equals(head) && (b.isHidden() || b.cubesAreHidden())) {
                valid = false;
                break;
            }
            if (b.getScaleX() <= 0 || b.getScaleY() <= 0 || b.getScaleZ() <= 0) cakeScales = false;
            RenderUtils.prepMatrixForBone(stack, b);
        }
        var h = model.bones().get(head);
        valid &= h != null;
        if (valid) stack.last().pose().translate(h.getPivotX() / 16f, h.getPivotY() / 16f, h.getPivotZ() / 16f);
        if (tears) LocalTears.capture(maid, key, profile, valid ? stack.last().pose() : null, light);
        if (cake)
            com.github.JumDa5he.moreanimation.facecake.FaceCakeRenderer.capture(maid, "tlm", model, model.geoModel(), texture, face, valid && cakeScales ? stack.last().pose() : null, buffers, light);
    }
}
