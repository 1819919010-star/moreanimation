package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.FaceHitProjection;
import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.ILocationModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 在原生绘制前使用 1.21 的定位器，保留头部坐标和耳根的局部偏移。
 */
public final class YsmFaceAnchors {
    private static boolean reported;

    private YsmFaceAnchors() {
    }

    public static void capture(Object animatable, PoseStack rendered) {
        try {
            var access = YsmAccess.require();
            if (!(access.entity.invoke(animatable) instanceof EntityMaid maid)
                    || !EffectRenderContext.mainEntity(maid) || !FaceInteractionState.wantsAnchors(maid.getId()))
                return;
            Object runtime = access.model.invoke(animatable);
            if (runtime == null || !(access.location.invoke(runtime) instanceof ILocationModel location)
                    || location.headBones().isEmpty()) return;

            var layout = YsmSkeleton.get(runtime, maid.getYsmModelId()).face(runtime);
            var named = layout.named();
            Object headBone = layout.selected().get("head");
            if (headBone == null) return;
            PoseStack stack = new PoseStack();
            stack.last().pose().set(rendered.last().pose());
            if (RenderUtils.prepMatrixForLocator(stack, location.headBones())) return;
            Matrix4f head = new Matrix4f(stack.last().pose());
            if (!head.isFinite() || Math.abs(head.determinant3x3()) < 1e-7f) return;
            ILocationBone headLocation = locate(headBone);

            Map<String, Vector3f> anchors = new HashMap<>();
            float halfWidth = 0.25f;
            Object leftEar = layout.selected().get("leftEar");
            Object rightEar = layout.selected().get("rightEar");
            if (leftEar != null && rightEar != null) {
                float span = pivot(leftEar).distance(pivot(rightEar)) / 16f;
                if (Float.isFinite(span) && span > 0.08f && span < 2f) halfWidth = span * 0.5f;
            }

            Object leftLid = named.get("lefteyelidbase");
            Object rightLid = named.get("righteyelidbase");
            if (leftLid != null && rightLid != null && named.containsKey("eyes") && named.containsKey("eyelid")) {
                float unit = pivot(leftLid).distance(pivot(rightLid)) / 4.65f;
                if (Float.isFinite(unit) && unit > 0.1f && unit < 4f) {
                    halfWidth = 3.5f * unit / 16f;
                    for (String side : List.of("left", "right")) {
                        Object lid = named.get(side + "eyelidbase");
                        PoseStack eye = belowHead(head, headLocation);
                        for (String part : List.of("eyes", "eyelid", side + "eyelid", side + "eyelidbase")) {
                            Object bone = named.get(part);
                            if (bone != null) RenderUtils.prepMatrixForBone(eye, locate(bone));
                        }
                        Vector3f point = pivot(lid);
                        point.x -= Math.signum(point.x - headLocation.getPivotX()) * 0.1f * unit;
                        point.z -= 0.525f * unit;
                        anchors.put(side + "Eye", eye.last().pose().transformPosition(point.div(16f)));
                    }
                }
            }

            Object commonEar = named.get("ear");
            Matrix4f inverseHead = new Matrix4f(head).invert();
            for (String side : List.of("left", "right")) {
                Object ear = side.equals("left") ? leftEar : rightEar;
                if (ear == null) continue;
                PoseStack earStack = belowHead(head, headLocation);
                if (commonEar != null) RenderUtils.prepMatrixForBone(earStack, locate(commonEar));
                RenderUtils.prepMatrixForBone(earStack, locate(ear));
                Vector3f root = pivot(ear).div(16f);
                Vector3f renderedRoot = earStack.last().pose().transformPosition(new Vector3f(root));
                anchors.put(side + "EarRoot", renderedRoot);
                Vector3f center = earStack.last().pose().transformPosition(
                        new Vector3f(root).add(0, halfWidth * 0.65f, 0));
                // 耳骨骼的局部 X 轴可能已旋转朝内；完成耳部变换后，沿头部左右轴向外偏移。
                // 耳根保持不变，实际命中与调试圈共用此中心。
                if (inverseHead.isFinite()) {
                    float outward = Math.signum(inverseHead.transformPosition(new Vector3f(renderedRoot)).x);
                    inverseHead.transformPosition(center);
                    center.add(outward * halfWidth * 0.70f, -halfWidth * 0.20f, 0);
                    head.transformPosition(center);
                }
                anchors.put(side + "Ear", center);
            }
            FaceHitProjection.capture(maid.getId(), head, halfWidth, halfWidth, anchors);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (!reported)
                org.apache.logging.log4j.LogManager.getLogger().warn("本次 YSM 面部锚点不可用，保留其他模型", error);
            reported = true;
        }
    }

    private static ILocationBone locate(Object bone) throws ReflectiveOperationException {
        return (ILocationBone) YsmAccess.require().locate.invoke(bone);
    }

    private static Vector3f pivot(Object bone) throws ReflectiveOperationException {
        ILocationBone location = locate(bone);
        return new Vector3f(location.getPivotX(), location.getPivotY(), location.getPivotZ());
    }

    private static PoseStack belowHead(Matrix4f head, ILocationBone location) {
        PoseStack stack = new PoseStack();
        stack.last().pose().set(head);
        stack.translate(-location.getPivotX() / 16f, -location.getPivotY() / 16f,
                -location.getPivotZ() / 16f);
        return stack;
    }
}
