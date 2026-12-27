package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.FaceInteractionMath;
import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.client.SackFaceOverlay;
import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.client.TailInteractionState;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class YsmAnimationBridge {
    private static final Logger LOG = LogManager.getLogger();
    private static final Set<String> SUPPORTED_ACTIONS = ActionCatalog.matching(ActionCatalog.Trait.YSM_BODY);
    private static final Set<String> SUPPORTED_EXPRESSIONS = ActionCatalog.matching(ActionCatalog.Trait.YSM_FACE);
    private static final Map<Object, PosePass> ACTIVE = new IdentityHashMap<>();
    private static final ArrayDeque<PosePass> FREE = new ArrayDeque<>();

    private record Claim(EntityMaid maid, UUID id, UUID session, Object world, Object runtime, YsmSkeleton skeleton,
                         long tick, long resources) {
    }

    private static final class PosePass {
        final YsmPoseBuffer original = new YsmPoseBuffer();
        final YsmPoseBuffer owned = new YsmPoseBuffer();
        Claim claim;
    }

    private static PosePass start(Object animatable) {
        if (ACTIVE.containsKey(animatable)) finish(animatable);
        var pass = FREE.isEmpty() ? new PosePass() : FREE.removeLast();
        ACTIVE.put(animatable, pass);
        return pass;
    }

    private static int channels(EntityMaid maid, YsmSkeleton skeleton, String name) {
        int mask = ProtectedExpressionBones.channels(maid, name);
        return skeleton.rootAlias(name) ? mask | ProtectedExpressionBones.channels(maid, "MRoot") : mask;
    }

    public static void applyOwned(Object animatable) {
        PosePass pass = ACTIVE.get(animatable);
        if (pass == null || pass.claim == null || !initialize()) return;
        var claim = pass.claim;
        try {
            if (!(renderAccess.owner(animatable) instanceof EntityMaid maid) || claim.maid != maid || maid.isRemoved()
                    || !claim.id.equals(maid.getUUID()) || claim.world != maid.level()
                    || !claim.session.equals(InteractionAnimationGuard.session(maid))
                    || claim.runtime != renderAccess.runtime(animatable) || claim.tick != maid.level().getGameTime()
                    || claim.resources != ProtectedExpressionBones.resourceGeneration()
                    || !claim.skeleton.same(renderAccess.boneMap(claim.runtime))) {
                pass.claim = null;
                pass.owned.clear();
                return;
            }
            ProtectedExpressionBones.ysm(maid, claim.skeleton.tails(claim.runtime));
            pass.owned.reapply(components, pass.original, name -> channels(maid, claim.skeleton, name));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            finish(animatable);
            warnModel(e);
        }
    }

    private static final Map<Object, Playing> PLAYING = new WeakHashMap<>();
    private static final Map<Object, ExpressionPlaying> PLAYING_EXPRESSIONS = new WeakHashMap<>();
    // 弱键只记录最近一次主体绘制，更新刻数时不产生 Long 装箱。
    private static final class LastDraw {
        long tick;
    }

    private static final Map<EntityMaid, LastDraw> YSM_RENDER_TICKS = new WeakHashMap<>();
    private static YsmAccess renderAccess;
    private static YsmChannels components;
    private static boolean initialized, disabled;

    private record Playing(String action, long start) {
    }

    private record ExpressionPlaying(String expression, long start) {
    }

    private record SackFaceBinding(Object runtime, Map<?, ?> source, int size, YsmTrackBindings tracks,
                                   Map<Object, Object> slots) {
    }

    private static final Map<UUID, SackFaceBinding> SACK_FACES = new LinkedHashMap<>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, SackFaceBinding> eldest) {
            return size() > 64;
        }
    };

    /**
     * 只在模型或骨骼对象换代时枚举骨架；稳定的套袋表情只检查少量已经绑定的脸部轨道。
     */
    private static YsmTrackBindings sackFaceBones(EntityMaid maid, Object runtime) throws ReflectiveOperationException {
        Map<?, ?> source = renderAccess.boneMap(runtime);
        var cached = SACK_FACES.get(maid.getUUID());
        if (cached != null && cached.runtime == runtime && cached.source == source && cached.size == source.size()) {
            boolean valid = true;
            for (var slot : cached.slots.entrySet())
                if (source.get(slot.getKey()) != slot.getValue()) {
                    valid = false;
                    break;
                }
            if (valid) return cached.tracks;
        }
        var named = new HashMap<String, Object>();
        var slots = new HashMap<Object, Object>();
        for (var entry : source.entrySet()) {
            String actual = renderAccess.boneName(entry.getValue());
            for (var track : SackFaceOverlay.BONES)
                if (track.equalsIgnoreCase(actual)) {
                    named.put(track, entry.getValue());
                    slots.put(entry.getKey(), entry.getValue());
                    break;
                }
        }
        var tracks = new YsmTrackBindings(named, Map.of());
        SACK_FACES.put(maid.getUUID(), new SackFaceBinding(runtime, source, source.size(), tracks, slots));
        return tracks;
    }

    public static void sampleSack(Object animatable, PoseStack stack) {
        YsmCollision.sampleSack(animatable, stack);
    }

    static void pinTail(Object animatable, Object runtime, EntityMaid maid) throws ReflectiveOperationException {
        var pass = ACTIVE.get(animatable);
        if (pass == null || pass.claim == null || pass.claim.maid != maid || pass.claim.runtime != runtime) return;
        com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker.pin(maid, runtime, (name, delta) -> {
            var bone = pass.claim.skeleton.named.get(name);
            if (bone == null) return false;
            for (int i = 0; i < 3; i++) {
                float old = components.read(bone, i + 3);
                pass.original.add(bone, i + 3, old);
                components.write(bone, i + 3, old + delta.get(i));
            }
            return true;
        });
    }

    public static void captureHitProxies(Object animatable, PoseStack stack, float partial) {
        YsmCollision.captureHitProxies(animatable, stack, partial);
    }

    public static void applyCollision(Object animatable, float partial, PoseStack stack) {
        YsmCollision.applyCollision(animatable, partial, stack);
    }

    public static void restoreCollision(Object animatable) {
        YsmCollision.restoreCollision(animatable);
    }

    public static void collisionBeforeDraw(Object runtime) {
        YsmCollision.collisionBeforeDraw(runtime);
    }

    public static void clearCollision() {
        SACK_FACES.clear();
        YsmCollision.clearCollision();
    }

    public static void forgetCollision(UUID entityId) {
        SACK_FACES.remove(entityId);
        YsmCollision.forgetCollision(entityId);
    }

    private YsmAnimationBridge() {
    }

    @SubscribeEvent
    public static void registerReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            YsmRenderPass.endFrame();
            YsmLeanGaze.clear();
            YsmStandingHandPose.clear();
            YsmSkeleton.clear();
            SACK_FACES.clear();
            for (Object a : ACTIVE.keySet().toArray()) finish(a);
            FREE.clear();
            YsmClipLibrary.clear();
            YsmCollision.clearCollision();
            modelWarning = false;
            PLAYING.clear();
            PLAYING_EXPRESSIONS.clear();
            YSM_RENDER_TICKS.clear();
        });
    }

    private static boolean initialize() {
        if (disabled) return false;
        if (initialized) return true;
        try {
            var access = YsmAccess.pose();
            renderAccess = access;
            components = access.channels;
            initialized = true;
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            fail(e);
            return false;
        }
    }

    public static void before(Object animatable) {
        finish(animatable);
    }

    public static void finish(Object animatable) {
        var pass = ACTIVE.remove(animatable);
        if (pass == null) return;
        pass.original.restore(components, YsmAnimationBridge::warnModel);
        pass.owned.clear();
        pass.claim = null;
        if (FREE.size() < 4) FREE.addLast(pass);
    }

    public static void after(Object animatable, float partialTick) {
        if (!initialize()) return;
        try {
            if (!(renderAccess.owner(animatable) instanceof EntityMaid maid)) return;
            if (EffectRenderContext.mainEntity(maid))
                YSM_RENDER_TICKS.computeIfAbsent(maid, ignored -> new LastDraw()).tick = maid.level().getGameTime();
            String action = MaidAnimationData.activeAction(maid);
            String expression = MaidAnimationData.effectiveExpression(maid);
            Playing previous = PLAYING.get(animatable);
            if (action.isEmpty()) {
                if (previous != null) {
                    PLAYING.remove(animatable);
                    LOG.debug("YSM animation ended action {} for maid {}", previous.action(), maid.getUUID());
                }
            } else if (!SUPPORTED_ACTIONS.contains(action)) {
                if (previous == null || !previous.action().equals(action)) {
                    PLAYING.put(animatable, new Playing(action, MaidAnimationData.activeStart(maid)));
                    LOG.warn("YSM bridge has no common animation data for action {} on maid {}",
                            action, maid.getUUID());
                }
            }

            long now = maid.level().getGameTime();
            long expressionStart = MaidAnimationData.expressionStart(maid);
            if (expressionStart == Long.MIN_VALUE) expressionStart = now;
            ExpressionPlaying previousExpression = PLAYING_EXPRESSIONS.get(animatable);
            boolean expressionChanged = previousExpression == null
                    || !previousExpression.expression().equals(expression)
                    || previousExpression.start() != expressionStart;
            if (expression.isEmpty()) {
                if (previousExpression != null) {
                    PLAYING_EXPRESSIONS.remove(animatable);
                    LOG.debug("YSM expression ended {} for maid {}",
                            previousExpression.expression(), maid.getUUID());
                }
            } else if (expressionChanged) {
                previousExpression = new ExpressionPlaying(expression, expressionStart);
                PLAYING_EXPRESSIONS.put(animatable, previousExpression);
                if (SUPPORTED_EXPRESSIONS.contains(expression)) {
                    LOG.debug("YSM expression started {} for maid {}", expression, maid.getUUID());
                } else {
                    LOG.warn("YSM bridge has no expression data for {} on maid {}", expression, maid.getUUID());
                }
            }

            boolean applyAction = SUPPORTED_ACTIONS.contains(action) && (!"moresleep5".equals(action) || GroomingSession.posed(maid));
            boolean applyExpression = SUPPORTED_EXPRESSIONS.contains(expression);
            if ("afraid".equals(expression)) {
                var sack = MaidSackState.of(maid);
                if (sack.active() && !sack.open()) applyExpression = false;
            }
            boolean tailExclusive = TailInteractionState.isInteractionActive(maid.getId());
            if (tailExclusive) applyAction = false;
            boolean applyTail = TailInteractionState.hasPose(maid.getId());
            FaceInteractionState.PoseSnapshot facePose = FaceInteractionState.poseFor(maid.getId());
            boolean faceActive = FaceInteractionState.faceOperationActive(maid.getId())
                    && !FaceInteractionState.slapPlaying(maid.getId());
            boolean applyFace = facePose != null;
            if (!applyAction && !applyExpression && !applyTail && !tailExclusive && !applyFace && !faceActive) {
                ProtectedExpressionBones.ysm(maid, null);
                return;
            }
            var actionClip = applyAction ? YsmClipLibrary.get(action) : null;
            var expressionClip = applyExpression ? YsmClipLibrary.get(expression) : null;
            applyAction = actionClip != null;
            applyExpression = expressionClip != null;
            long actionStart = MaidAnimationData.activeStart(maid);
            boolean actionChanged = applyAction && (previous == null || !previous.action().equals(action)
                    || previous.start() != actionStart);
            if (actionChanged) {
                PLAYING.put(animatable, new Playing(action, actionStart));
                LOG.debug("YSM animation started action {} for maid {}", action, maid.getUUID());
            }
            Object runtime = renderAccess.runtime(animatable);
            if (runtime == null) return;
            PosePass pass = start(animatable);
            var saved = pass.original;
            double faceTime = !applyExpression ? 0 : (now - previousExpression.start() + partialTick) / 20.0;
            if (applyExpression && "afraid".equals(expression) && !applyAction && !tailExclusive && !applyTail
                    && !faceActive && !applyFace && InteractionAnimationGuard.session(maid) == null) {
                ProtectedExpressionBones.ysm(maid, null);
                new YsmClipPlayer(maid, sackFaceBones(maid, runtime), saved)
                        .face(expression, expressionClip, faceTime, null, partialTick);
                return;
            }
            var skeleton = YsmSkeleton.get(runtime, maid.getYsmModelId());
            var byName = skeleton.named;
            var tails = skeleton.tails(runtime);
            ProtectedExpressionBones.ysm(maid, tails);
            boolean debug = LOG.isDebugEnabled();
            Set<String> missingBones = actionChanged && debug ? new LinkedHashSet<>() : null;
            Set<String> missingExpressionBones = applyExpression && expressionChanged && debug ? new LinkedHashSet<>() : null;
            var player = new YsmClipPlayer(maid, skeleton.tracks, saved);
            if (applyAction) player.body(action, actionClip, (now - actionStart + partialTick) / 20.0, missingBones);
            if (ActionCatalog.has(action, ActionCatalog.Trait.TAIL_STEP))
                TailStepTracks.ysm(maid, tails, byName, partialTick, saved);
            if (applyExpression) player.face(expression, expressionClip, faceTime, missingExpressionBones, partialTick);
            if (applyTail) applyProceduralTail(maid.getId(), tails, tailExclusive, byName, saved);
            if (applyFace) applyProceduralFace(maid.getId(), runtime, skeleton, facePose, saved);
            var ownership = InteractionAnimationGuard.session(maid);
            if (ownership != null) {
                var owned = pass.owned;
                var selected = skeleton.protectedBones();
                int count = selected.prepare(maid);
                for (int i = 0; i < count; i++) {
                    String key = selected.name(i);
                    int mask = selected.mask(i);
                    var bone = byName.get(key);
                    for (int component = 0; component < 9; component++) {
                        if ((mask & (1 << (component / 3))) != 0)
                            owned.add(bone, component, components.read(bone, component), key);
                    }
                }
                pass.claim = new Claim(maid, maid.getUUID(), ownership, maid.level(), runtime, skeleton, now,
                        ProtectedExpressionBones.resourceGeneration());
            }
            if (missingBones != null) {
                LOG.debug("YSM animation action {} applied {} bone components to maid {}",
                        action, saved.size(), maid.getUUID());
                if (!missingBones.isEmpty()) {
                    LOG.debug("YSM animation action {} skipped {} absent bones on maid {}: {}",
                            action, missingBones.size(), maid.getUUID(), missingBones.stream().limit(8).toList());
                }
            }
            if (missingExpressionBones != null) {
                LOG.debug("YSM expression {} applied with {} missing bones to maid {}",
                        expression, missingExpressionBones.size(), maid.getUUID());
            }
        } catch (Exception | LinkageError e) {
            finish(animatable);
            warnModel(e);
        }
    }

    public static boolean wasRenderedRecently(int entityId) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !(minecraft.level.getEntity(entityId) instanceof EntityMaid maid)) return false;
        return wasRenderedRecently(maid);
    }

    public static boolean wasRenderedRecently(EntityMaid maid) {
        LastDraw drawn = YSM_RENDER_TICKS.get(maid);
        if (drawn == null || maid.isRemoved() || maid.level() != Minecraft.getInstance().level) return false;
        long age = maid.level().getGameTime() - drawn.tick;
        return age >= 0 && age <= 5;
    }

    private static void applyProceduralFace(int id, Object runtime, YsmSkeleton skeleton,
                                            FaceInteractionState.PoseSnapshot pose, YsmPoseBuffer saved)
            throws ReflectiveOperationException {
        Map<String, Object> byName = skeleton.named;
        Object head = findBone(byName, "Head", "MHead", "AllHead", "Head2");
        if (head != null) applyProceduralHeadBone(head, pose, saved);
        if (pose.clickOnly()) return;
        var parts = skeleton.ears(runtime);
        for (var entry : byName.entrySet()) {
            var part = parts.get(entry.getKey());
            if (part == null && !parts.isEmpty()) continue;
            int side = part == null ? FaceInteractionState.earSide(entry.getKey()) : part.side();
            if (!FaceInteractionState.ownsEar(id, side)) continue;
            if (part == null && skeleton.face(runtime).selected().get(side < 0 ? "leftEar" : "rightEar") != entry.getValue())
                continue;
            float segment = part == null ? 0 : part.segment();
            boolean segmented = part != null && part.segmented();
            applyProceduralEarBone(entry.getValue(), side < 0 ? pose.left() : pose.right(),
                    FaceInteractionState.earRotationWeight(segment, segmented),
                    FaceInteractionState.earPositionWeight(segment, segmented),
                    FaceInteractionState.earStretchWeight(segment, segmented), side < 0, segment == 0, saved);
        }
    }

    private static void applyProceduralHeadBone(Object bone, FaceInteractionState.PoseSnapshot pose,
                                                YsmPoseBuffer saved) throws ReflectiveOperationException {
        Vector3f initial = renderAccess.bindRotation(bone);
        Vector3f rotation = FaceInteractionMath.compose(initial.x(), initial.y(), initial.z(),
                pose.headPitch(), pose.headYaw(), 0);
        saveAndSet(bone, 0, rotation.x(), saved);
        saveAndSet(bone, 1, rotation.y(), saved);
        saveAndSet(bone, 2, rotation.z(), saved);
        addComponent(bone, 3, -pose.headOffsetX(), saved);
        addComponent(bone, 4, pose.headOffsetY(), saved);
    }

    private static void applyProceduralEarBone(Object bone, FaceInteractionState.EarPoseSnapshot pose,
                                               float rotationWeight, float positionWeight,
                                               float stretchWeight, boolean left, boolean root, YsmPoseBuffer saved)
            throws ReflectiveOperationException {
        Vector3f initial = renderAccess.bindRotation(bone);

        Vector3f rotation = FaceInteractionMath.compose(initial.x(), initial.y(), initial.z(),
                pose.pitch() * rotationWeight, pose.yaw() * rotationWeight, pose.roll() * rotationWeight);
        saveAndSet(bone, 0, rotation.x(), saved);
        saveAndSet(bone, 1, rotation.y(), saved);
        saveAndSet(bone, 2, rotation.z(), saved);
        addComponent(bone, 3, -pose.offsetX() * positionWeight, saved);
        addComponent(bone, 4, pose.offsetY() * positionWeight, saved);
        addComponent(bone, 5, FaceInteractionState.earDepthOffset(pose) * positionWeight, saved);
        int component = 6 + FaceInteractionMath.longitudinalAxis(initial.x(), initial.y(), initial.z());
        float scale = components.read(bone, component);
        if (root) {
            Vector3f compensation = FaceInteractionMath.earRootCompensation(left,
                    initial.x(), initial.y(), initial.z(), pose.pitch() * rotationWeight,
                    pose.yaw() * rotationWeight, pose.roll() * rotationWeight,
                    1.0f + pose.stretch() * stretchWeight);
            addComponent(bone, 3, -compensation.x, saved);
            addComponent(bone, 4, compensation.y, saved);
            addComponent(bone, 5, compensation.z, saved);
        }
        saveAndSet(bone, component, scale * (1.0f + pose.stretch() * stretchWeight), saved);
    }

    private static void addComponent(Object bone, int component, float offset, YsmPoseBuffer saved)
            throws ReflectiveOperationException {
        float current = components.read(bone, component);
        if (offset == 0) return;
        saved.add(bone, component, current);
        components.write(bone, component, current + offset);
    }

    private static void saveAndSet(Object bone, int component, float value, YsmPoseBuffer saved)
            throws ReflectiveOperationException {
        float current = components.read(bone, component);
        if (Float.floatToIntBits(current) == Float.floatToIntBits(value)) return;
        saved.add(bone, component, current);
        components.write(bone, component, value);
    }

    private static Object findBone(Map<String, Object> byName, String... candidates) {
        for (String candidate : candidates) {
            Object exact = byName.get(candidate);
            if (exact != null) return exact;
            for (Map.Entry<String, Object> entry : byName.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(candidate)) return entry.getValue();
            }
        }
        return null;
    }

    private static void applyProceduralTail(int maidId, TailGroups.Layout layout, boolean exclusive,
                                            Map<String, Object> byName,
                                            YsmPoseBuffer saved) throws ReflectiveOperationException {
        if (layout.bindings().isEmpty()) return;
        Map<String, TailInteractionState.PoseSnapshot> poses = new HashMap<>();
        for (var entry : layout.bindings().entrySet()) {
            Object bone = byName.get(entry.getKey());
            if (bone == null) continue;
            var binding = entry.getValue();
            String tail = binding.tailId();
            if (!poses.containsKey(tail)) poses.put(tail, TailInteractionState.poseFor(maidId, tail));
            var pose = poses.get(tail);
            if (pose == null) continue;
            int segment = binding.segment();
            float rotationX = components.read(bone, 0);
            float rotationY = components.read(bone, 1);
            float rotationZ = components.read(bone, 2);
            saved.add(bone, 0, rotationX);
            saved.add(bone, 1, rotationY);
            saved.add(bone, 2, rotationZ);
            if (exclusive && TailInteractionState.ownsTailForCollision(maidId, tail)) {
                Vector3f rest = renderAccess.bindRotation(bone);
                rotationX = rest.x;
                rotationY = rest.y;
                rotationZ = rest.z;
            }
            float yaw = pose.yawForSegment(segment);
            float pitch = pose.pitchForSegment(segment);

            components.write(bone, 0, rotationX - pitch);
            components.write(bone, 1, rotationY - yaw);
            components.write(bone, 2, rotationZ - yaw * 0.08f);
        }
    }

    private static boolean modelWarning;

    private static void warnModel(Throwable error) {
        if (modelWarning) return;
        modelWarning = true;
        LOG.warn("当前 YSM 骨架无法应用附加姿态，已撤销本次写入", error);
    }

    private static void fail(Throwable e) {
        if (!disabled) LOG.error("Disabling YSM animation bridge; retaining original YSM rendering", e);
        disabled = true;
    }
}
