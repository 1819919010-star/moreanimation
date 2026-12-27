package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.tears.LocalTears;
import com.github.JumDa5he.moreanimation.client.tears.TearProfile;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeClient;
import com.github.JumDa5he.moreanimation.facecake.FaceCakeRenderer;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.ILocationModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 流泪与脸部附着共用最终头链；不参与桥接器的姿态保存、恢复和写入。
 */
public final class YsmTearAnchors {
    private static Method entity, model, bones, name, location, locate, hidden, childrenHidden;
    private static boolean failed, attachmentFailed;

    private record Node(ILocationBone pose, Object raw) {
    }

    private record Layout(Object boneMap, int count, String modelId, List<Node> chain, ILocationBone head,
                          Object revision, Object revisionKey, TearProfile.Geometry geometry) {
    }

    private static final Map<Object, Layout> LAYOUTS = new WeakHashMap<>();
    private static final PoseStack WORK = new PoseStack();

    public static void clear() {
        failed = false;
        attachmentFailed = false;
        LAYOUTS.clear();
        YsmTearProfiles.clear();
    }

    private static void initialize() throws ReflectiveOperationException {
        if (entity != null) return;
        var access = YsmAccess.require();
        model = access.model;
        bones = access.bones;
        name = access.name;
        location = access.location;
        hidden = access.hidden;
        childrenHidden = access.childrenHidden;
        locate = access.locate;
        entity = access.entity;
    }

    private static Layout layout(Object runtime, Map<?, ?> source, String modelId) throws ReflectiveOperationException {
        var cached = LAYOUTS.get(runtime);
        if (cached != null && cached.boneMap == source && cached.count == source.size() && cached.modelId.equals(modelId)
                && (cached.revisionKey == null || source.get(cached.revisionKey) == cached.revision)) return cached;
        Map<String, ILocationBone> poses = new HashMap<>();
        Map<ILocationBone, Object> originals = new IdentityHashMap<>();
        Map<ILocationBone, String> names = new IdentityHashMap<>();
        Object revisionKey = null;
        for (var entry : source.entrySet()) {
            Object raw = entry.getValue();
            String n = (String) name.invoke(raw);
            var pose = (ILocationBone) locate.invoke(raw);
            poses.put(n, pose);
            originals.put(pose, raw);
            names.put(pose, n);
            if (n.equals("Head")) revisionKey = entry.getKey();
        }
        Object revision = originals.get(poses.get("Head"));
        var geometry = YsmTearProfiles.geometry(runtime, revision, modelId, poses);
        var originalChain = ((ILocationModel) location.invoke(runtime)).headBones();
        String headName = geometry.tears() != null ? geometry.tears().head() : geometry.face() != null ? geometry.face().head() : "";
        // 两种资料意外指向不同头部时保留原泪痕头链，附着物安全隐藏。
        if (geometry.face() != null && !geometry.face().head().equals(headName))
            geometry = new TearProfile.Geometry(geometry.tears(), null);
        List<Node> chain = new ArrayList<>();
        if (!originalChain.isEmpty() && headName.equals(names.get(originalChain.get(originalChain.size() - 1))))
            for (var pose : originalChain) {
                Object raw = originals.get(pose);
                if (raw == null) {
                    chain.clear();
                    break;
                }
                chain.add(new Node(pose, raw));
            }
        cached = new Layout(source, source.size(), modelId, List.copyOf(chain), poses.get(headName), revision, revisionKey, geometry);
        if (LAYOUTS.size() >= 128) LAYOUTS.clear();
        LAYOUTS.put(runtime, cached);
        return cached;
    }

    public static void capture(Object animatable, Object texture, PoseStack rendered, MultiBufferSource buffers, int light) {
        YsmRetchAnchors.capture(animatable, texture, rendered, buffers, light);
        if (failed || !LocalTears.hasStates() && !FaceCakeClient.hasAnyOrProbe()) return;
        try {
            initialize();
            Object actual = entity.invoke(animatable);
            if (!(actual instanceof EntityMaid maid)) return;
            boolean tears = LocalTears.accepts(maid, buffers), cake = maid.isYsmModel() && FaceCakeRenderer.accepts(maid, buffers);
            if (!tears && !cake) return;
            Object runtime = model.invoke(animatable);
            if (runtime == null) return;
            var layout = layout(runtime, (Map<?, ?>) bones.invoke(runtime), maid.getYsmModelId());
            var profile = layout.geometry.tears();
            var face = layout.geometry.face();
            var key = tears ? new LocalTears.ModelKey("ysm", runtime, texture, layout.revision) : null;
            boolean valid = !layout.chain.isEmpty() && layout.head != null, cakeScales = true;
            PoseStack stack = WORK;
            stack.last().pose().set(rendered.last().pose());
            stack.last().normal().set(rendered.last().normal());
            for (var node : layout.chain) {
                var pose = node.pose;
                if (Math.abs(pose.getScaleX() * pose.getScaleY() * pose.getScaleZ()) < 1e-8f
                        || (Boolean) childrenHidden.invoke(node.raw) || pose == layout.head && (Boolean) hidden.invoke(node.raw)) {
                    valid = false;
                    break;
                }
                if (pose.getScaleX() <= 0 || pose.getScaleY() <= 0 || pose.getScaleZ() <= 0) cakeScales = false;
                RenderUtils.prepMatrixForBone(stack, pose);
            }
            if (valid)
                stack.last().pose().translate(layout.head.getPivotX() / 16f, layout.head.getPivotY() / 16f, layout.head.getPivotZ() / 16f);
            if (tears) LocalTears.capture(maid, key, profile, valid ? stack.last().pose() : null, light);
            if (cake)
                FaceCakeRenderer.capture(maid, "ysm", runtime, layout.revision, texture, face, valid && cakeScales ? stack.last().pose() : null, buffers, light);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            failed = true;
            org.apache.logging.log4j.LogManager.getLogger().warn("YSM 脸部采样不可用，原有动画桥保持不变", ex);
        }
    }

    public static void drawAttachment(Object animatable, MultiBufferSource buffers, int light) {
        if (failed || attachmentFailed || entity == null || !FaceCakeClient.hasAnyOrProbe()) return;
        try {
            if (entity.invoke(animatable) instanceof EntityMaid maid) FaceCakeRenderer.draw(maid, buffers, light);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            attachmentFailed = true;
            org.apache.logging.log4j.LogManager.getLogger().warn("YSM 蛋糕附着暂不可用，流泪和原模型继续渲染", ex);
        }
    }
}
