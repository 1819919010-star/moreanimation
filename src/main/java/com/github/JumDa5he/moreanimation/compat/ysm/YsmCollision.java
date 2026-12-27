package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker;
import com.github.JumDa5he.moreanimation.collision.client.CollisionForceState;
import com.github.JumDa5he.moreanimation.collision.client.CollisionLegRig;
import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay;
import com.github.JumDa5he.moreanimation.collision.client.CollisionTailRig;
import com.github.JumDa5he.moreanimation.collision.client.PoseContactRig;
import com.github.JumDa5he.moreanimation.collision.client.SackYsmMask;
import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.JumDa5he.moreanimation.sack.client.SackRender;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.mojang.blaze3d.vertex.PoseStack;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Quaternionf;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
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
    private static MethodHandle entity, model, bones;
    private static Method name, bind;
    private static Method[] setters;
    private static YsmChannels channels;
    private static boolean disabled;

    private static boolean initialize() {
        if (disabled) return false;
        if (entity != null) return true;
        try {
            var access = YsmAccess.require();
            model = getter(access.model);
            bones = getter(access.bones);
            name = access.name;
            bind = access.bind;
            setters = access.setterMethods();
            channels = access.channels;
            entity = getter(access.entity);
            return true;
        } catch (ReflectiveOperationException | LinkageError ex) {
            disabled = true;
            LOG.warn("YSM 碰撞绑定不可用，保留原模型绘制", ex);
            return false;
        }
    }

    private static MethodHandle getter(Method method) throws IllegalAccessException {
        return MethodHandles.publicLookup().unreflect(method).asType(MethodType.methodType(Object.class, Object.class));
    }

    /** 一次绑定后直接取实体、运行时和骨表，避免每次绘制为无参反射创建参数数组。 */
    private static Object read(MethodHandle getter, Object receiver) throws ReflectiveOperationException {
        try {
            return getter.invokeExact(receiver);
        } catch (Throwable failure) {
            throw new ReflectiveOperationException(failure);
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
    private static Method collisionHeadChain, collisionLeftChain, collisionRightChain;
    private static final int[] COLLISION_COMPONENT = {0, 2, 3, 4, 5, 1, 6, 7, 8};

    private static final CollisionModelOverlay.Rig NO_COLLISION_BONES = new CollisionModelOverlay.Rig(null, null, null, null, null);
    private static boolean collisionWarning;

    /**
     * 使用当前酒狐模型的真实头部父链；全身根节点永远不参与上身摆动。
     */
    private static CollisionModelOverlay.Rig collisionRig(EntityMaid maid, Object runtime) throws ReflectiveOperationException {
        var cached = COLLISION_BINDINGS.get(maid.getUUID());
        String modelId = maid.getYsmModelId();
        var skeleton = YsmSkeleton.get(runtime, modelId);
        if (cached != null && cached.runtime == runtime && cached.skeleton == skeleton && Objects.equals(cached.modelId, modelId)) {
            return cached.rig;
        }
        Map<String, Object> named = skeleton.named;
        if (collisionHeadChain == null) {
            collisionHeadChain = runtime.getClass().getMethod("oOOOooO00oo0oOooooOO0Oo0");
            collisionLeftChain = runtime.getClass().getMethod("OOOOo0O0oO0OOo0O0O0Oo0O0");
            collisionRightChain = runtime.getClass().getMethod("oo0OoO00oOoo000O0000o0oo");
        }
        Object headChain = collisionHeadChain.invoke(runtime);
        List<?> chain = headChain instanceof List<?> found ? found : List.of();
        List<?>[] paths = {chain, (List<?>) collisionLeftChain.invoke(runtime), (List<?>) collisionRightChain.invoke(runtime)};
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
            var pose = GroomingYsm.contactAccess().pose();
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
     * 在最终绘制状态采样三个部位。尚未受力的女仆同样可以接受第一次推拉。
     */
    public static void sampleSack(Object animatable, PoseStack stack) {
        if (!SackRender.active() || !initialize()) return;
        try {
            if (!(read(entity, animatable) instanceof EntityMaid maid)
                    || !SackRender.draws(maid)) return;
            Object runtime = read(model, animatable);
            if (runtime != null && read(bones, runtime) instanceof Map<?, ?> source)
                SackYsmMask.prepare(maid, runtime, source, name, stack);
        } catch (ReflectiveOperationException | LinkageError ex) {
            org.apache.logging.log4j.LogManager.getLogger().debug("本次麻袋绘制无法读取模型", ex);
        }
    }

    public static void captureHitProxies(Object animatable, PoseStack stack, float partial) {
        if (!initialize()) return;
        try {
            if (!(read(entity, animatable) instanceof EntityMaid maid)
                    || !BoneHitPicker.wants(maid)) return;
            Object runtime = read(model, animatable);
            if (runtime != null && read(bones, runtime) instanceof Map<?, ?> source) {
                BoneHitPicker.ysm(maid, runtime, source, name, stack, partial);
                if (com.github.JumDa5he.moreanimation.client.TailStepClient.active())
                    YsmAnimationBridge.pinTail(animatable, runtime, maid);
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            // 当前绘制没有可读取的最终骨架，旧快照会自然失效。
        }
    }

    public static void applyCollision(Object animatable, float partial, PoseStack stack) {
        if (!initialize()) return;
        Object runtime = null;
        EntityMaid target = null;
        try {
            if (!(read(entity, animatable) instanceof EntityMaid maid)) return;
            target = maid;
            if (SackRender.draws(maid) && SackRender.hiddenFace()) return;
            var pose = CollisionForceState.sample(maid, partial);
            if (pose == null && !CollisionModelOverlay.needsRestSupport(maid) && !CollisionModelOverlay.needsHand(maid))
                return;
            runtime = read(model, animatable);
            if (runtime == null) {
                if (CollisionForceState.wantsReport(maid))
                    CollisionForceState.applied(maid, "YSM", "", "当前模型没有运行时骨架", 0, 0, 0, false);
                return;
            }
            var rig = collisionRig(maid, runtime);
            if (rig == NO_COLLISION_BONES) {
                if (CollisionForceState.wantsReport(maid))
                    CollisionForceState.applied(maid, "YSM", "", "当前模型骨骼接口不可用", 0, 0, 0, false);
                return;
            }
            COLLISION_ACTIVE.put(animatable, rig);
            rig.render(maid, pose, "YSM", stack, partial);
            if (rig.hasReport()) COLLISION_DRAW_CHECKS.put(runtime, rig);
        } catch (ReflectiveOperationException | RuntimeException e) {
            restoreCollision(animatable);
            if (runtime != null && target != null)
                COLLISION_BINDINGS.put(target.getUUID(), new CollisionBinding(runtime, target.getYsmModelId(), null, NO_COLLISION_BONES));
            warnCollision(e);
        }
    }

    public static void restoreCollision(Object animatable) {
        var rig = COLLISION_ACTIVE.remove(animatable);
        if (rig == null) return;
        if (!COLLISION_DRAW_CHECKS.isEmpty()) COLLISION_DRAW_CHECKS.values().remove(rig);
        try {
            rig.restore();
        } catch (RuntimeException e) {
            warnCollision(e);
        }
    }

    public static void collisionBeforeDraw(Object runtime) {
        if (COLLISION_DRAW_CHECKS.isEmpty()) return;
        var rig = COLLISION_DRAW_CHECKS.remove(runtime);
        if (rig != null) rig.beforeDraw();
    }

    private static void warnCollision(Exception error) {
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
            } catch (RuntimeException e) {
                warnCollision(e);
            }
        }
    }


    private YsmCollision() {
    }
}
