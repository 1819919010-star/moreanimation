package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker;
import com.github.JumDa5he.moreanimation.collision.client.CollisionForceState;
import com.github.JumDa5he.moreanimation.collision.client.CollisionLegRig;
import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay;
import com.github.JumDa5he.moreanimation.collision.client.CollisionTailRig;
import com.github.JumDa5he.moreanimation.collision.client.PoseContactRig;
import com.github.JumDa5he.moreanimation.collision.client.SackYsmMask;
import com.github.JumDa5he.moreanimation.sack.client.SackRender;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.ILocationModel;
import com.mojang.blaze3d.vertex.PoseStack;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Quaternionf;

import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 仅负责绑定物理关节、捕获最终姿态和恢复临时碰撞反馈。
 */
final class YsmCollision {
    private static final Logger LOG = LogManager.getLogger();
    private static YsmAccess renderAccess;
    private static Method name, bind;
    private static YsmChannels channels;
    private static Method[] setters;
    private static boolean disabled;

    private static boolean initialize() {
        if (disabled) return false;
        if (renderAccess != null) return true;
        try {
            var access = YsmAccess.require();
            name = access.name;
            bind = access.bind;
            var pose = YsmAccess.pose();
            channels = pose.channels;
            setters = pose.setterMethods();
            renderAccess = access;
            return true;
        } catch (ReflectiveOperationException | LinkageError ex) {
            disabled = true;
            LOG.warn("YSM 碰撞绑定不可用，保留原模型绘制", ex);
            return false;
        }
    }

    private record CollisionBinding(Object runtime, String modelId, YsmSkeleton skeleton,
                                    CollisionModelOverlay.Rig rig) {
    }

    private static final Map<UUID, CollisionBinding> COLLISION_BINDINGS = new LinkedHashMap<>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, CollisionBinding> eldest) {
            return size() > 64;
        }
    };
    private static final Map<Object, CollisionModelOverlay.Rig> COLLISION_ACTIVE = new IdentityHashMap<>();
    private static final Map<Object, CollisionModelOverlay.Rig> COLLISION_DRAW_CHECKS = new IdentityHashMap<>();
    private static final int[] COLLISION_COMPONENT = {0, 2, 3, 4, 5, 1, 6, 7, 8};

    private static final CollisionModelOverlay.Rig NO_COLLISION_BONES = new CollisionModelOverlay.Rig(null, null, null, null, null);
    private static boolean collisionWarning;

    /**
     * 使用当前酒狐模型的真实头部父链；全身根节点永远不参与上身摆动。
     */
    private static CollisionModelOverlay.Rig collisionRig(EntityMaid maid, Object runtime, YsmSkeleton skeleton)
            throws ReflectiveOperationException {
        var cached = COLLISION_BINDINGS.get(maid.getUUID());
        String modelId = maid.getYsmModelId();
        if (cached != null && cached.runtime == runtime && cached.skeleton == skeleton && Objects.equals(cached.modelId, modelId)) {
            return cached.rig;
        }
        Map<String, Object> named = skeleton.named;
        var access = YsmAccess.require();
        if (!(access.location.invoke(runtime) instanceof ILocationModel locator)) return NO_COLLISION_BONES;
        var nativeBones = new IdentityHashMap<ILocationBone, Object>();
        for (Object raw : named.values()) {
            if (access.locate.getDeclaringClass().isInstance(raw) && access.locate.invoke(raw) instanceof ILocationBone pose)
                nativeBones.put(pose, raw);
        }
        List<?> chain = nativeChain(locator.headBones(), nativeBones);
        List<?>[] paths = {chain, nativeChain(locator.leftHandBones(), nativeBones),
                nativeChain(locator.rightHandBones(), nativeBones)};
        // 标准人形和酒狐的上下身是 AllBody 的两个分支。缺少独立下身标志时只加头手反馈。
        Object hips = named.get("AllBody"), lower = named.get("DownBody");
        boolean splitBody = hips != null && lower != null && chain.contains(hips) && !chain.contains(lower);
        String torso = named.get("UpBody") != null && chain.contains(named.get("UpBody")) ? "UpBody" : "UpperBody";
        Object upper = named.get(torso);
        var rig = new CollisionModelOverlay.Rig(splitBody && upper != null && chain.contains(upper) ? collisionJoint(torso, upper, paths) : null,
                collisionJoint("Head", named.get("Head"), paths), collisionJoint("LeftArm", named.get("LeftArm"), paths),
                collisionJoint("RightArm", named.get("RightArm"), paths))
                .withNeck(collisionNeck(chain, named.get("Head"), paths))
                .withArms(collisionJoint("LeftForeArm", named.get("LeftForeArm"), paths), collisionJoint("LeftHand", named.get("LeftHand"), paths),
                        collisionJoint("RightForeArm", named.get("RightForeArm"), paths), collisionJoint("RightHand", named.get("RightHand"), paths))
                .withTails(CollisionTailRig.ysm(runtime, named, setters, bind))
                .withLegs(CollisionLegRig.ysm(maid, runtime, named))
                .withContacts(PoseContactRig.ysm(maid, runtime, named));
        COLLISION_BINDINGS.put(maid.getUUID(), new CollisionBinding(runtime, modelId, skeleton, rig));
        return rig;
    }

    // 只使用可以沿定位器回溯的完整父链，缺少一节时不能把后续骨骼误作根节点。
    private static List<?> nativeChain(List<? extends ILocationBone> path, Map<ILocationBone, Object> nativeBones) {
        if (path == null || path.size() > 128) return List.of();
        var result = new java.util.ArrayList<Object>(path.size());
        for (var part : path) {
            var raw = nativeBones.get(part);
            if (raw == null) return List.of();
            result.add(raw);
        }
        return result;
    }

    private static CollisionModelOverlay.Joint collisionNeck(List<?> chain, Object head, List<?>[] paths)
            throws ReflectiveOperationException {
        if (head == null) return null;
        Object allHead = null;
        int end = chain.indexOf(head);
        if (end < 0) return null;
        for (int i = end - 1; i >= 0; i--) {
            Object bone = chain.get(i);
            String n = (String) name.invoke(bone);
            if (n.equalsIgnoreCase("neck")) return collisionJoint(n, bone, paths);
            if (allHead == null && n.equals("AllHead")) allHead = bone;
        }
        if (allHead != null) try {
            var pose = YsmAccess.require().locate;
            var h = (ILocationBone) pose.invoke(head);
            var n = (ILocationBone) pose.invoke(allHead);
            float height = h.getPivotY() - n.getPivotY();
            if (height > .1f && height < 4) return collisionJoint("AllHead", allHead, paths);
        } catch (Exception | LinkageError ignored) {
            // 当前模型无法确认颈块时在头部下方使用虚拟支点。
        }
        return null;
    }

    private static CollisionModelOverlay.Joint collisionJoint(String boneName, Object bone, List<?>[] paths)
            throws ReflectiveOperationException {
        if (bone == null) return null;
        Object[] parents = new Object[0];
        for (var path : paths) {
            int index = path == null ? -1 : path.indexOf(bone);
            if (index >= 0) {
                parents = path.subList(0, index).toArray();
                break;
            }
        }
        var ancestors = parents;
        String parentName = parents.length == 0 ? "" : (String) name.invoke(parents[parents.length - 1]);
        return new CollisionModelOverlay.Joint(boneName, parentName) {
            @Override
            protected void parentRotation(Quaternionf out) {
                out.identity();
                try {
                    for (Object parent : ancestors) {
                        float x = channels.read(parent, 0);
                        float y = channels.read(parent, 1);
                        float z = channels.read(parent, 2);
                        out.rotateZYX(z, y, x);
                    }
                } catch (Throwable e) {
                    throw new IllegalStateException(e);
                }
            }

            @Override
            protected float read(int axis) {
                try {
                    return channels.read(bone, COLLISION_COMPONENT[axis]);
                } catch (Throwable e) {
                    throw new IllegalStateException(e);
                }
            }

            @Override
            protected void write(int axis, float value) {
                try {
                    channels.write(bone, COLLISION_COMPONENT[axis], value);
                } catch (Throwable e) {
                    throw new IllegalStateException(e);
                }
            }
        };
    }

    /**
     * 仅读取定位器和当前骨架。缺少写入能力时，麻袋及命中采样仍可单独使用。
     */
    public static void sampleSack(Object animatable, PoseStack stack) {
        if (!SackRender.active()) return;
        try {
            var access = YsmAccess.require();
            if (!(access.owner(animatable) instanceof EntityMaid maid) || !SackRender.draws(maid)) return;
            Object runtime = access.runtime(animatable);
            if (runtime == null) return;
            var source = access.boneMap(runtime);
            if (source != null) SackYsmMask.prepare(maid, runtime, source, access.name, stack);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            LOG.debug("本次麻袋绘制无法读取模型", ex);
        }
    }

    public static void captureHitProxies(Object animatable, PoseStack stack, float partial) {
        try {
            var access = YsmAccess.require();
            if (!(access.owner(animatable) instanceof EntityMaid maid) || !BoneHitPicker.wants(maid)) return;
            Object runtime = access.runtime(animatable);
            if (runtime == null) return;
            var skeleton = YsmSkeleton.get(runtime, maid.getYsmModelId());
            BoneHitPicker.ysm(maid, runtime, skeleton, skeleton.named, stack, partial);
            if (com.github.JumDa5he.moreanimation.client.TailStepClient.active())
                YsmAnimationBridge.pinTail(animatable, runtime, maid);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // 当前绘制没有可读取的最终骨架，旧快照会自然失效。
        }
    }

    public static void applyCollision(Object animatable, float partial, PoseStack stack) {
        if (!initialize()) return;
        Object runtime = null;
        EntityMaid target = null;
        YsmSkeleton skeleton = null;
        try {
            if (!(renderAccess.owner(animatable) instanceof EntityMaid maid)) return;
            target = maid;
            if (SackRender.draws(maid) && SackRender.hiddenFace()) return;
            var pose = CollisionForceState.sample(maid, partial);
            if (pose == null && !CollisionModelOverlay.needsRestSupport(maid) && !CollisionModelOverlay.needsHand(maid))
                return;
            runtime = renderAccess.runtime(animatable);
            if (runtime == null) {
                if (CollisionForceState.wantsReport(maid))
                    CollisionForceState.applied(maid, "YSM", "", "当前模型没有运行时骨架", 0, 0, 0, false);
                return;
            }
            skeleton = YsmSkeleton.get(runtime, maid.getYsmModelId());
            var rig = collisionRig(maid, runtime, skeleton);
            if (rig == NO_COLLISION_BONES) {
                if (CollisionForceState.wantsReport(maid))
                    CollisionForceState.applied(maid, "YSM", "", "当前模型骨骼接口不可用", 0, 0, 0, false);
                return;
            }
            COLLISION_ACTIVE.put(animatable, rig);
            rig.render(maid, pose, "YSM", stack, partial);
            if (rig.hasReport()) COLLISION_DRAW_CHECKS.put(runtime, rig);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            restoreCollision(animatable);
            if (skeleton != null && target != null)
                COLLISION_BINDINGS.put(target.getUUID(), new CollisionBinding(runtime, target.getYsmModelId(), skeleton, NO_COLLISION_BONES));
            warnCollision(e);
        }
    }

    public static void restoreCollision(Object animatable) {
        var rig = COLLISION_ACTIVE.remove(animatable);
        if (rig == null) return;
        if (!COLLISION_DRAW_CHECKS.isEmpty()) COLLISION_DRAW_CHECKS.values().remove(rig);
        try {
            rig.restore();
        } catch (RuntimeException | LinkageError e) {
            warnCollision(e);
        }
    }

    public static void collisionBeforeDraw(Object runtime) {
        if (COLLISION_DRAW_CHECKS.isEmpty()) return;
        var rig = COLLISION_DRAW_CHECKS.remove(runtime);
        if (rig != null) rig.beforeDraw();
    }

    private static void warnCollision(Throwable error) {
        if (!collisionWarning) {
            collisionWarning = true;
            LOG.warn("当前模型的碰撞姿态不可用，已跳过其不兼容的绑定", error);
        }
    }

    public static void clearCollision() {
        YsmSkeleton.clear();
        for (Object a : COLLISION_ACTIVE.keySet().toArray()) restoreCollision(a);
        COLLISION_BINDINGS.clear();
        COLLISION_DRAW_CHECKS.clear();
        collisionWarning = false;
    }

    public static void forgetCollision(UUID entityId) {
        var binding = COLLISION_BINDINGS.remove(entityId);
        if (binding != null && COLLISION_ACTIVE.values().remove(binding.rig)) {
            COLLISION_DRAW_CHECKS.values().remove(binding.rig);
            try {
                binding.rig.restore();
            } catch (RuntimeException | LinkageError e) {
                warnCollision(e);
            }
        }
    }

    private YsmCollision() {
    }
}
