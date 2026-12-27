package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.FaceHitProjection;
import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.ILocationModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class YsmFaceAnchors {
    private static Method entity, model, location, track, setTrack, asLocation, bind;
    private static final Method[] abs = new Method[3], pivot = new Method[3];
    private static boolean ready, failed;
    private static final Map<Object, Pending> PENDING = new IdentityHashMap<>();

    private record Pending(Object animatable, int id, Object runtime, Map<String, Object> selected,
                           Map<String, Object> named, Map<Object, Boolean> tracked) {
    }

    private static void initialize() throws ReflectiveOperationException {
        if (ready) return;
        var access = YsmAccess.require();
        model = access.model;
        bind = access.bind;
        location = access.location;
        asLocation = access.locate;
        entity = access.entity;
        track = access.track();
        setTrack = access.setTrack();
        for (int i = 0; i < 3; i++) {
            abs[i] = access.absolute(i);
            pivot[i] = access.pivot(i);
        }
        ready = true;
    }

    public static void prepare(Object animatable) {
        finish(animatable);
        if (failed) return;
        try {
            initialize();
            Object e = entity.invoke(animatable);
            if (!(e instanceof EntityMaid maid) || !FaceInteractionState.wantsAnchors(maid.getId())) return;
            Object runtime = model.invoke(animatable);
            if (runtime == null) return;
            var layout = YsmSkeleton.get(runtime, maid.getYsmModelId()).face(runtime);
            var named = layout.named();
            var selected = layout.selected();
            ILocationModel loc = (ILocationModel) location.invoke(runtime);
            if (loc.headBones().isEmpty() || !selected.containsKey("head")) return;
            Map<Object, Boolean> tracked = new IdentityHashMap<>();
            PENDING.put(animatable, new Pending(animatable, maid.getId(), runtime, selected, named, tracked));
            for (Object bone : selected.values()) {
                if (tracked.containsKey(bone)) continue;
                boolean enabled = (Boolean) track.invoke(bone);
                tracked.put(bone, enabled);
                if (!enabled) setTrack.invoke(bone, true);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            finish(animatable);
            fail(error);
        }
    }

    public static void capture(Object animatable, PoseStack rendered) {
        Pending p = PENDING.get(animatable);
        if (p == null) return;
        try {
            if (model.invoke(animatable) != p.runtime) return;
            ILocationModel loc = (ILocationModel) location.invoke(p.runtime);
            PoseStack stack = new PoseStack();
            stack.last().pose().set(rendered.last().pose());
            if (RenderUtils.prepMatrixForLocator(stack, loc.headBones())) return;
            Matrix4f head = new Matrix4f(stack.last().pose());
            Vector3f expected = head.transformPosition(new Vector3f());
            Vector3f rawHead = read(abs, p.selected.get("head")).div(16);


            Matrix4f root = rendered.last().pose();
            Vector3f localHead = root.transformPosition(new Vector3f(rawHead));
            boolean modelSpace = localHead.distanceSquared(expected) < .0004f;
            boolean viewSpace = rawHead.distanceSquared(expected) < .0004f;
            Map<String, Vector3f> anchors = new HashMap<>();
            if (modelSpace || viewSpace) for (var entry : p.selected.entrySet()) {
                if (entry.getKey().equals("head") || entry.getKey().endsWith("Eye")) continue;
                Vector3f point = read(abs, entry.getValue()).div(16);
                if (modelSpace) root.transformPosition(point);
                if (point.isFinite()) anchors.put(entry.getKey(), point);
            }
            float width = .25f;
            Object le = p.selected.get("leftEar"), re = p.selected.get("rightEar");
            if (le != null && re != null) {
                float span = read(pivot, le).distance(read(pivot, re)) / 16f;
                if (span > .08f && span < 2) width = span * .5f;
            }


            Object lb = p.named.get("lefteyelidbase"), rb = p.named.get("righteyelidbase");
            if (lb != null && rb != null && p.named.containsKey("eyelid") && p.named.containsKey("eyes")) {
                float unit = read(pivot, lb).distance(read(pivot, rb)) / 4.65f;
                if (Float.isFinite(unit) && unit > .1f && unit < 4) {
                    width = 3.5f * unit / 16f;
                    for (String side : List.of("left", "right")) {
                        Object base = p.named.get(side + "eyelidbase");
                        PoseStack eyeStack = belowHead(head, p);
                        for (String key : List.of("eyes", "eyelid", side + "eyelid", side + "eyelidbase")) {
                            Object bone = p.named.get(key);
                            if (bone != null) RenderUtils.prepMatrixForBone(eyeStack, locate(bone));
                        }
                        Vector3f v = read(pivot, base);
                        v.x -= Math.signum(v.x - read(pivot, p.selected.get("head")).x) * .1f * unit;
                        v.z -= .525f * unit;
                        anchors.put(side + "Eye", eyeStack.last().pose().transformPosition(v.div(16)));
                    }
                }
            }


            if (p.named.containsKey("ear")) for (String side : List.of("left", "right")) {
                Object bone = p.selected.get(side + "Ear");
                if (bone == null) continue;
                PoseStack earStack = belowHead(head, p);
                RenderUtils.prepMatrixForBone(earStack, locate(p.named.get("ear")));
                RenderUtils.prepMatrixForBone(earStack, locate(bone));
                Vector3f v = read(pivot, bone).div(16);
                anchors.put(side + "EarRoot", earStack.last().pose().transformPosition(new Vector3f(v)));


                Vector3f rest = (Vector3f) bind.invoke(bone);
                Vector3f mid = new Quaternionf().rotationZYX(rest.z, rest.y, rest.x).conjugate()
                        .transform(new Vector3f(0, width * .65f, 0));
                anchors.put(side + "Ear", earStack.last().pose().transformPosition(v.add(mid)));
            }
            FaceHitProjection.capture(p.id, head, width, width, anchors);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            fail(ex);
        } finally {
            finish(animatable);
        }
    }

    private static ILocationBone locate(Object bone) throws ReflectiveOperationException {
        return (ILocationBone) asLocation.invoke(bone);
    }

    private static PoseStack belowHead(Matrix4f head, Pending p) throws ReflectiveOperationException {
        PoseStack stack = new PoseStack();
        stack.last().pose().set(head);
        Vector3f hp = read(pivot, p.selected.get("head")).div(16);
        stack.translate(-hp.x, -hp.y, -hp.z);
        return stack;
    }

    private static Vector3f read(Method[] methods, Object bone) throws ReflectiveOperationException {
        return new Vector3f(((Number) methods[0].invoke(bone)).floatValue(), ((Number) methods[1].invoke(bone)).floatValue(), ((Number) methods[2].invoke(bone)).floatValue());
    }

    public static void finish(Object animatable) {
        Pending pending = PENDING.remove(animatable);
        if (pending == null) return;
        pending.tracked.forEach((bone, original) -> {
            if (original) return;
            try {
                setTrack.invoke(bone, false);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                fail(error);
            }
        });
    }

    private static void fail(Throwable ex) {
        if (failed) return;
        failed = true;
        FaceHitProjection.clear();
        org.apache.logging.log4j.LogManager.getLogger().warn("当前 YSM 的面部锚点不可用，保留其余动画", ex);
    }
}
