package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.FaceInteractionMath;
import com.github.JumDa5he.moreanimation.client.FaceInteractionState;
import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.client.SackFaceOverlay;
import com.github.JumDa5he.moreanimation.client.TailGroups;
import com.github.JumDa5he.moreanimation.client.TailInteractionState;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

@Mod.EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class YsmAnimationBridge {
    private static final Logger LOG = LogManager.getLogger();
    private static final Set<String> SUPPORTED_ACTIONS = ActionCatalog.matching(ActionCatalog.Trait.YSM_BODY);
    private static final Set<String> SUPPORTED_EXPRESSIONS = ActionCatalog.matching(ActionCatalog.Trait.YSM_FACE);
    private static final Map<Object, PosePass> ACTIVE = new IdentityHashMap<>();
    private static final ArrayDeque<PosePass> FREE = new ArrayDeque<>();

    private record Claim(EntityMaid maid, UUID session, Object world, Object runtime, YsmSkeleton skeleton, long tick) {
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

    public static void applyOwned(Object animatable) {
        PosePass pass = ACTIVE.get(animatable);
        if (pass == null || pass.claim == null || !initialize()) return;
        var claim = pass.claim;
        try {
            if (!(entity.invoke(animatable) instanceof EntityMaid maid) || claim.maid != maid
                    || claim.world != maid.level() || !claim.session.equals(InteractionAnimationGuard.session(maid))
                    || claim.runtime != model.invoke(animatable) || claim.tick != maid.level().getGameTime()) return;
            Map<?, ?> current = (Map<?, ?>) bones.invoke(claim.runtime);
            if (claim.skeleton.same(current)) pass.owned.reapply(channels, pass.original);
        } catch (ReflectiveOperationException | RuntimeException e) {
            finish(animatable);
            warnModel(e);
        }
    }

    public static void forgetOwned(Object animatable) {
        var pass = ACTIVE.get(animatable);
        if (pass != null) {
            pass.owned.clear();
            pass.claim = null;
        }
    }

    private static final Map<Object, Playing> PLAYING = new WeakHashMap<>();
    private static final Map<Object, ExpressionPlaying> PLAYING_EXPRESSIONS = new WeakHashMap<>();
    private static final Map<EntityMaid, Long> YSM_RENDER_TICKS = new WeakHashMap<>();
    private static Method entity, model, bones, name, bind;
    private static YsmChannels channels;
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
        var source = (Map<?, ?>) bones.invoke(runtime);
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
            String actual = (String) name.invoke(entry.getValue());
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
                float old = channels.read(bone, i + 3);
                pass.original.add(bone, i + 3, old);
                channels.write(bone, i + 3, old + delta.get(i));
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
            var access = YsmAccess.require();
            entity = access.entity;
            model = access.model;
            bones = access.bones;
            name = access.name;
            bind = access.bind;
            channels = access.channels;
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
        pass.original.restore(channels, YsmAnimationBridge::fail);
        pass.owned.clear();
        pass.claim = null;
        if (FREE.size() < 4) FREE.addLast(pass);
    }

    public static void after(Object animatable, float partialTick) {
        if (!initialize()) return;
        try {
            if (!(entity.invoke(animatable) instanceof EntityMaid maid)) return;
            YSM_RENDER_TICKS.put(maid, maid.level().getGameTime());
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
            if (!applyAction && !applyExpression && !applyTail && !tailExclusive && !applyFace && !faceActive) return;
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
            Object runtime = model.invoke(animatable);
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
            Set<String> missingBones = actionChanged ? new LinkedHashSet<>() : null;
            Set<String> missingExpressionBones = expressionChanged ? new LinkedHashSet<>() : null;
            var player = new YsmClipPlayer(maid, skeleton.tracks, saved);
            if (applyAction) player.body(action, actionClip, (now - actionStart + partialTick) / 20.0, missingBones);
            if (ActionCatalog.has(action, ActionCatalog.Trait.TAIL_STEP))
                TailStepTracks.ysm(maid, tails, byName, partialTick, saved);
            if (applyExpression) player.face(expression, expressionClip, faceTime, missingExpressionBones, partialTick);
            if (applyTail) applyProceduralTail(maid.getId(), tails, byName, saved);
            if (applyFace) applyProceduralFace(maid.getId(), runtime, skeleton, facePose, saved);
            var ownership = InteractionAnimationGuard.session(maid);
            if (ownership != null) {
                var owned = pass.owned;
                var selection = skeleton.protectedBones();
                int count = selection.prepare(maid);
                for (int i = 0; i < count; i++) {
                    Object bone = byName.get(selection.name(i));
                    int mask = selection.mask(i);
                    for (int component = 0; component < 9; component++)
                        if ((mask & (1 << (component / 3))) != 0)
                            owned.add(bone, component, channels.read(bone, component));
                }
                pass.claim = new Claim(maid, ownership, maid.level(), runtime, skeleton, now);
            }
            if (actionChanged) {
                LOG.debug("YSM animation action {} applied {} bone components to maid {}",
                        action, saved.size(), maid.getUUID());
                if (missingBones != null && !missingBones.isEmpty()) {
                    LOG.debug("YSM animation action {} skipped {} absent bones on maid {}: {}",
                            action, missingBones.size(), maid.getUUID(), missingBones.stream().limit(8).toList());
                }
            }
            if (expressionChanged && applyExpression) {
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
        Long tick = YSM_RENDER_TICKS.get(maid);
        return tick != null && minecraft.level.getGameTime() - tick <= 5L;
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
            if (part == null && !entry.getKey().equalsIgnoreCase(side < 0 ? "Left_ear" : "Right_ear")
                    && !entry.getKey().equalsIgnoreCase(side < 0 ? "LeftEar" : "RightEar")) continue;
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
        Vector3f initial = (Vector3f) bind.invoke(bone);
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
        Vector3f initial = (Vector3f) bind.invoke(bone);

        Vector3f rotation = FaceInteractionMath.compose(initial.x(), initial.y(), initial.z(),
                pose.pitch() * rotationWeight, pose.yaw() * rotationWeight, pose.roll() * rotationWeight);
        saveAndSet(bone, 0, rotation.x(), saved);
        saveAndSet(bone, 1, rotation.y(), saved);
        saveAndSet(bone, 2, rotation.z(), saved);
        addComponent(bone, 3, -pose.offsetX() * positionWeight, saved);
        addComponent(bone, 4, pose.offsetY() * positionWeight, saved);
        addComponent(bone, 5, FaceInteractionState.earDepthOffset(pose) * positionWeight, saved);
        int component = 6 + FaceInteractionMath.longitudinalAxis(initial.x(), initial.y(), initial.z());
        float scale = channels.read(bone, component);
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
        float current = channels.read(bone, component);
        saved.add(bone, component, current);
        channels.write(bone, component, current + offset);
    }

    private static void saveAndSet(Object bone, int component, float value, YsmPoseBuffer saved)
            throws ReflectiveOperationException {
        float current = channels.read(bone, component);
        saved.add(bone, component, current);
        channels.write(bone, component, value);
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

    private static void applyProceduralTail(int maidId, TailGroups.Layout layout,
                                            Map<String, Object> byName,
                                            YsmPoseBuffer saved) throws ReflectiveOperationException {
        for (Map.Entry<String, Object> entry : byName.entrySet()) {
            var binding = layout.bindings().get(entry.getKey());
            if (binding == null) continue;
            var pose = TailInteractionState.poseFor(maidId, binding.tailId());
            if (pose == null) continue;
            int segment = binding.segment();
            Object bone = entry.getValue();
            float rotationX = channels.read(bone, 0);
            float rotationY = channels.read(bone, 1);
            float rotationZ = channels.read(bone, 2);
            saved.add(bone, 0, rotationX);
            saved.add(bone, 1, rotationY);
            saved.add(bone, 2, rotationZ);
            if (TailInteractionState.isInteractionActive(maidId) && TailInteractionState.ownsTailForCollision(maidId, binding.tailId())) {
                Vector3f rest = (Vector3f) bind.invoke(bone);
                rotationX = rest.x;
                rotationY = rest.y;
                rotationZ = rest.z;
            }
            float yaw = pose.yawForSegment(segment);
            float pitch = pose.pitchForSegment(segment);

            channels.write(bone, 0, rotationX - pitch);
            channels.write(bone, 1, rotationY - yaw);
            channels.write(bone, 2, rotationZ - yaw * 0.08f);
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
