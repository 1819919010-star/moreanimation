package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.animation.TailSpringMath;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.compat.network.SessionInput;
import com.github.JumDa5he.moreanimation.compat.network.TailInteractionRequestPacket;
import com.github.JumDa5he.moreanimation.compat.network.TailPoseData;
import com.github.JumDa5he.moreanimation.compat.network.TailPoseUpdatePacket;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT)
public final class TailInteractionState {
    private static final double SEARCH_DISTANCE = 6.0;
    public static final float TAIL_DRAG_SENSITIVITY = 1.85f;
    public static final float MAX_TAIL_YAW = (float) Math.toRadians(55.0);
    public static final float MIN_TAIL_PITCH = (float) Math.toRadians(-40.0);
    public static final float MAX_TAIL_PITCH = (float) Math.toRadians(50.0);
    public static final float MAX_ANGULAR_VELOCITY = (float) Math.toRadians(9.0);
    public static final float MAX_TARGET_CHANGE_PER_UPDATE = (float) Math.toRadians(18.0);
    public static final float RETURN_STIFFNESS_MULTIPLIER = 0.58f;
    public static final double SAFE_ZONE_WIDTH = 0.70;
    public static final double SAFE_ZONE_HEIGHT = 0.65;
    private static final Map<Integer, Map<String, SmoothedPose>> POSES = new HashMap<>();
    private static final Map<Integer, Boolean> INTERACTIONS = new HashMap<>();

    private record Owner(UUID uuid, UUID session, String model, boolean ysm, String ysmModel, String texture, int form,
                         Vec3 position) {
        boolean matches(EntityMaid maid) {
            return uuid.equals(maid.getUUID()) && Objects.equals(session, InteractionAnimationGuard.session(maid))
                    && model.equals(maid.getModelId()) && ysm == maid.isYsmModel()
                    && ysmModel.equals(maid.getYsmModelId()) && texture.equals(maid.getYsmModelTexture())
                    && form == MaidAnimationData.formMode(maid);
        }
    }

    private static final Map<Integer, Owner> OWNERS = new HashMap<>();
    private static Object world;
    private static boolean active, grabbed, pointerOverTail, overstretchActive, invalidModel;
    private static MaidRef targetRef;
    private static SessionInput.Cursor cursor;
    private static int maidId = -1, syncTicker;
    private static String selected = "";
    private static TailHitProjection.Grab grabReference;
    private static Vec3 pointerGoal;
    private static double lastPointerX, lastPointerY;
    private static float startYaw, startPitch, lastSentYaw = Float.NaN, lastSentPitch = Float.NaN;
    private static long interactionStartTime;

    private TailInteractionState() {
    }

    @SubscribeEvent
    public static void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        checkWorld();
        for (int id : new ArrayList<>(OWNERS.keySet())) checkOwner(id, false);
        INTERACTIONS.keySet().removeIf(id -> mc.level == null || !(mc.level.getEntity(id) instanceof EntityMaid));
        while (ClientKeyMappings.TAIL_INTERACTION.consumeClick()) {
            if (active) requestStop();
            else if (mc.screen == null) requestNearestMaid();
        }
        while (ClientKeyMappings.TAIL_SNIFF.consumeClick()) if (active) beginSniff();
        if (active) {
            if (invalidModel || mc.player == null || mc.level == null || !mc.player.isAlive()
                    || !(mc.level.getEntity(maidId) instanceof EntityMaid maid) || !targetRef.matches(maid) || !maid.isAlive()
                    || mc.player.distanceToSqr(maid) > 64 || !(mc.screen instanceof TailInteractionScreen))
                requestStop();
            else {
                if (!selected.isEmpty() && TailHitProjection.find(selected) == null && TailHitProjection.stale())
                    requestStop();
                if (active && grabbed && GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS)
                    releaseGrab();
                mc.options.keyUp.setDown(false);
                mc.options.keyDown.setDown(false);
                mc.options.keyLeft.setDown(false);
                mc.options.keyRight.setDown(false);
                mc.options.keyJump.setDown(false);
                mc.options.keyShift.setDown(false);
                mc.player.setDeltaMovement(Vec3.ZERO);
                TailSniffCamera.tick();
                if (active && grabbed && ++syncTicker >= 3) {
                    syncTicker = 0;
                    SmoothedPose pose = localPose();
                    sendPose(true, false);
                }
            }
        }
        var entities = POSES.entrySet().iterator();
        while (entities.hasNext()) {
            var entity = entities.next();
            if (mc.level == null || mc.level.getEntity(entity.getKey()) == null) {
                INTERACTIONS.remove(entity.getKey());
                entities.remove();
                continue;
            }
            var tails = entity.getValue().values().iterator();
            while (tails.hasNext()) {
                var pose = tails.next();
                pose.tick();
                if (pose.canDiscard()) tails.remove();
            }
            if (entity.getValue().isEmpty() && !INTERACTIONS.containsKey(entity.getKey())) entities.remove();
        }
    }

    @SubscribeEvent
    public static void loggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clearLocal();
        POSES.clear();
        INTERACTIONS.clear();
        OWNERS.clear();
        world = null;
        GeckoTailAnchors.clear();
    }

    public static void reloadPoses() {
        requestStop();
        POSES.clear();
        INTERACTIONS.clear();
        OWNERS.clear();
        TailHitProjection.clear();
    }

    private static void checkWorld() {
        Object now = Minecraft.getInstance().level;
        if (world != now) {
            clearLocal();
            POSES.clear();
            INTERACTIONS.clear();
            OWNERS.clear();
            world = now;
        }
    }

    private static boolean checkOwner(int id, boolean create) {
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(id) instanceof EntityMaid maid)) {
            POSES.remove(id);
            INTERACTIONS.remove(id);
            OWNERS.remove(id);
            return false;
        }
        var old = OWNERS.get(id);
        if (old != null && !old.matches(maid)) {
            POSES.remove(id);
            INTERACTIONS.remove(id);
            OWNERS.remove(id);
            if (active && id == maidId) modelChanged();
            return false;
        }
        if (old != null && old.position.distanceToSqr(maid.position()) > 16) {
            // 瞬移只消除绘制跨越，不修改弹簧的当前角度、速度或服务端意图。
            for (var p : POSES.getOrDefault(id, Map.of()).values()) p.alignPrevious();
            if (active && id == maidId && grabbed) releaseGrab();
        }
        if (old != null || create)
            OWNERS.put(id, new Owner(maid.getUUID(), InteractionAnimationGuard.session(maid), maid.getModelId(), maid.isYsmModel(), maid.getYsmModelId(),
                    maid.getYsmModelTexture(), MaidAnimationData.formMode(maid), maid.position()));
        return old != null || create;
    }

    private static void requestNearestMaid() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        EntityMaid maid = mc.level.getEntitiesOfClass(EntityMaid.class, mc.player.getBoundingBox().inflate(SEARCH_DISTANCE),
                m -> m.isAlive() && m.isOwnedBy(mc.player)).stream().min(Comparator.comparingDouble(mc.player::distanceToSqr)).orElse(null);
        if (maid == null) {
            mc.player.displayClientMessage(Component.translatable("message.moreanimation.no_tail_target"), true);
            return;
        }
        MoreAnimationNetwork.CHANNEL.sendToServer(new TailInteractionRequestPacket(new MaidRef(maid), null));
    }

    public static void beginConfirmed(MaidRef target, UUID token, boolean sitting) {
        int id = target.id();
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !(mc.level.getEntity(id) instanceof EntityMaid)) return;
        checkWorld();
        clearLocal();
        targetRef = target;
        cursor = new SessionInput.Cursor(token);
        active = true;
        maidId = id;
        INTERACTIONS.put(id, sitting);
        POSES.remove(id);
        checkOwner(id, true);
        interactionStartTime = mc.level.getGameTime();
        mc.setScreen(new TailInteractionScreen(token));
    }

    private static void clearLocal() {
        TailSniffCamera.clear();
        TailHitProjection.clear();
        selected = "";
        grabReference = null;
        pointerGoal = null;
        targetRef = null;
        cursor = null;
        int old = maidId;
        INTERACTIONS.remove(old);
        POSES.remove(old);
        OWNERS.remove(old);
        active = grabbed = pointerOverTail = overstretchActive = invalidModel = false;
        maidId = -1;
        syncTicker = 0;
        lastSentYaw = lastSentPitch = Float.NaN;
    }

    public static void endConfirmed(UUID token) {
        if (cursor != null && cursor.token().equals(token)) endConfirmed();
    }

    public static void endConfirmed() {
        clearLocal();
        var mc = Minecraft.getInstance();
        if (mc.screen instanceof TailInteractionScreen s) s.closeFromServer();
    }

    static void screenRemoved(UUID token) {
        if (cursor != null && cursor.token().equals(token)) requestStop();
    }

    public static void requestStop() {
        if (!active) return;
        var close = new TailInteractionRequestPacket(targetRef, cursor.token());
        endConfirmed();
        MoreAnimationNetwork.CHANNEL.sendToServer(close);
    }

    public static boolean wantsAnchors(int id) {
        return active && maidId == id && !invalidModel;
    }

    public static void modelChanged() {
        invalidModel = true;
    }

    public static String selectedTail() {
        return selected;
    }

    public static void selectDefault(String id) {
        if (selected.isEmpty()) selected = id;
    }

    public static boolean isSniffing() {
        return TailSniffCamera.active();
    }

    private static SmoothedPose localPose() {
        return pose(maidId, selected);
    }

    private static SmoothedPose pose(int id, String tail) {
        return POSES.computeIfAbsent(id, k -> new HashMap<>()).computeIfAbsent(tail, k -> new SmoothedPose());
    }

    public static boolean beginGrab(double x, double y) {
        if (!active || isSniffing()) return false;
        var hit = TailHitProjection.hit(x, y);
        if (hit == null) return false;
        var reference = TailHitProjection.grab(hit, x, y, null);
        if (reference == null) return false;
        selected = hit.id();
        grabReference = reference;
        pointerGoal = reference.point();
        lastPointerX = x;
        lastPointerY = y;
        SmoothedPose p = localPose();
        p.frozen = false;
        startYaw = p.currentYaw[0] / TailSpringMath.ROOT_WEIGHT;
        startPitch = p.currentPitch[0] / TailSpringMath.ROOT_WEIGHT;
        grabbed = true;
        p.setTarget(startYaw, startPitch, true);
        setDragBaseline(p);
        overstretchActive = !safeZone(x, y);
        sendPose(true, false);
        return true;
    }

    public static void releaseGrab() {
        if (!grabbed) return;
        grabbed = false;
        overstretchActive = false;
        grabReference = null;
        pointerGoal = null;
        localPose().setTarget(0, 0, false);
        sendPose(false, false);
    }

    public static void updatePointer(double x, double y) {
        if (!active || isSniffing()) {
            pointerOverTail = false;
            return;
        }
        pointerOverTail = TailHitProjection.hit(x, y) != null;
        if (!grabbed || grabReference == null) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(maidId) instanceof EntityMaid maid)) return;
        if (TailHitProjection.invalid(grabReference)) {
            releaseGrab();
            return;
        }
        if (TailHitProjection.needsRebase(grabReference)) {
            // 视角、变焦或模型父级变化时保留同一尾巴和目标角，以上一鼠标位置重建参考。
            var next = TailHitProjection.grab(TailHitProjection.find(selected), lastPointerX, lastPointerY, grabReference);
            if (next == null) {
                releaseGrab();
                return;
            }
            grabReference = next;
            setDragBaseline(localPose());
        }
        Vec3 target = TailHitProjection.drag(grabReference, x, y);
        if (target == null) return;
        Vec3 right = grabReference.right(), delta = target.subtract(grabReference.origin());
        // 投影只给出目标，材质点仍由实际骨链用固定骨长追随，近景不会移动实体。
        pointerGoal = grabReference.point().add(delta);
        float yaw = softLimit(startYaw + (float) Math.atan2(delta.dot(right), .68) * TAIL_DRAG_SENSITIVITY, MAX_TAIL_YAW, MAX_TAIL_YAW);
        float pitch = softLimit(startPitch + (float) Math.atan2(delta.dot(grabReference.up()), Math.sqrt(.68 * .68 + Math.pow(delta.dot(right), 2))) * TAIL_DRAG_SENSITIVITY, -MIN_TAIL_PITCH, MAX_TAIL_PITCH);
        var p = localPose();
        p.setTarget(limitTargetStep(p.targetYaw, yaw), limitTargetStep(p.targetPitch, pitch), true);
        lastPointerX = x;
        lastPointerY = y;
        boolean over = !safeZone(x, y);
        if (over != overstretchActive) {
            overstretchActive = over;
            sendPose(true, false);
        }
    }

    private static void setDragBaseline(SmoothedPose p) {
        // 反解原有软限幅，保证重建参考且鼠标未动时不会再次压小原目标角。
        startYaw = unlimit(p.targetYaw, MAX_TAIL_YAW, MAX_TAIL_YAW);
        startPitch = unlimit(p.targetPitch, -MIN_TAIL_PITCH, MAX_TAIL_PITCH);
    }

    private static float unlimit(float value, float negative, float positive) {
        float limit = value < 0 ? negative : positive;
        double t = Mth.clamp(value / limit, -.999999f, .999999f);
        return (float) (limit * .5 * Math.log((1 + t) / (1 - t)));
    }

    private static boolean safeZone(double x, double y) {
        var w = Minecraft.getInstance().getWindow();
        return Math.abs(x / w.getGuiScaledWidth() - .5) <= SAFE_ZONE_WIDTH * .5 && Math.abs(y / w.getGuiScaledHeight() - .5) <= SAFE_ZONE_HEIGHT * .5;
    }

    private static float softLimit(float value, float negative, float positive) {
        if (!Float.isFinite(value)) return 0;
        float limit = value < 0 ? negative : positive;
        return limit * (float) Math.tanh(value / limit);
    }

    private static float limitTargetStep(float current, float value) {
        return Float.isFinite(value) ? Mth.clamp(value, current - MAX_TARGET_CHANGE_PER_UPDATE, current + MAX_TARGET_CHANGE_PER_UPDATE) : current;
    }

    public static void beginSniff() {
        if (!active || isSniffing()) return;
        var target = TailHitProjection.find(selected);
        if (target == null) {
            var mc = Minecraft.getInstance();
            if (mc.player != null)
                mc.player.displayClientMessage(Component.translatable("message.moreanimation.select_tail"), true);
            return;
        }
        if (!TailSniffCamera.begin(target)) return;
        grabbed = false;
        overstretchActive = false;
        grabReference = null;
        pointerGoal = null;
        var p = localPose();
        p.frozen = true;
        p.alignPrevious();
        Arrays.fill(p.velocityYaw, 0);
        Arrays.fill(p.velocityPitch, 0);
        sendPose(false, true);
    }

    public static void sniffFinished() {
        if (!active) return;
        grabbed = false;
        overstretchActive = false;
        grabReference = null;
        pointerGoal = null;
        var p = localPose();
        p.frozen = false;
        p.setTarget(0, 0, false);
        sendPose(false, false);
    }

    private static void sendPose(boolean holding, boolean frozen) {
        if (maidId < 0 || selected.isEmpty()) return;
        var p = localPose();
        lastSentYaw = holding || frozen ? p.targetYaw : 0;
        lastSentPitch = holding || frozen ? p.targetPitch : 0;
        var data = frozen ? TailPoseData.freeze(selected, lastSentYaw, lastSentPitch, p.currentYaw, p.currentPitch)
                : new TailPoseData(selected, holding, false, lastSentYaw, lastSentPitch);
        MoreAnimationNetwork.CHANNEL.sendToServer(new TailPoseUpdatePacket(cursor.next(), data, holding && overstretchActive));
    }

    public static void receiveRemotePose(int id, boolean interaction, boolean sitting, TailPoseData data) {
        String tail = data.tail();
        checkWorld();
        if (active && id == maidId) return;
        if (!interaction) {
            INTERACTIONS.remove(id);
            POSES.remove(id);
            OWNERS.remove(id);
            return;
        }
        if (!checkOwner(id, true)) return;
        INTERACTIONS.put(id, sitting);
        if (tail.isEmpty()) return;
        var tails = POSES.get(id);
        if (tails != null && !tails.containsKey(tail) && tails.size() >= 128) return;
        var p = pose(id, tail);
        p.frozen = data.frozen();
        p.setTarget(data.grabbed() || p.frozen ? data.yaw() : 0, data.grabbed() || p.frozen ? data.pitch() : 0, data.grabbed());
        if (p.frozen) {
            data.applyFrozen(p.currentYaw, p.currentPitch);
            Arrays.fill(p.velocityYaw, 0);
            Arrays.fill(p.velocityPitch, 0);
            p.alignPrevious();
        }
    }

    private static boolean validOwner(int id) {
        checkWorld();
        var mc = Minecraft.getInstance();
        var owner = OWNERS.get(id);
        return owner != null && mc.level != null && mc.level.getEntity(id) instanceof EntityMaid maid && owner.matches(maid);
    }

    public static boolean isInteractionActive(int id) {
        return validOwner(id) && INTERACTIONS.containsKey(id);
    }

    /**
     * 吸尾、拖动、固定和松手回弹期间，只有这条尾巴交给原互动。
     */
    public static boolean ownsTailForCollision(int id, String group) {
        if (active && maidId == id && selected.equals(group) && (grabbed || isSniffing())) return true;
        if (POSES.isEmpty()) return false;
        var tails = POSES.get(id);
        if (tails == null) return false;
        var pose = tails.get(group);
        return pose != null && (pose.holding || pose.frozen || !pose.isEffectivelyZero()) && validOwner(id);
    }

    /** 连松手后的回弹也算动态状态，避免在此期间沿用动作自带的固定骨表。 */
    static boolean mayOwnTail(int id) {
        return active && maidId == id || !POSES.isEmpty() && POSES.containsKey(id);
    }

    public static boolean usesSittingBase(int id) {
        return validOwner(id) && Boolean.TRUE.equals(INTERACTIONS.get(id));
    }

    /**
     * 鼠标当前命中的那团尾毛；射线只在原来的互动里解算一次。
     */
    public static Vec3 collisionGrabPoint(int id, String group) {
        if (!active || id != maidId || !grabbed || !selected.equals(group) || grabReference == null) return null;
        return grabReference.point();
    }

    public static Vec3 collisionGoal(int id, String group) {
        return active && grabbed && id == maidId && selected.equals(group) ? pointerGoal : null;
    }

    public static boolean hasPose(int id) {
        return validOwner(id) && POSES.containsKey(id) && !POSES.get(id).isEmpty();
    }

    public static PoseSnapshot poseFor(int id, String tail) {
        if (!validOwner(id)) return null;
        var p = POSES.getOrDefault(id, Map.of()).get(tail);
        return p == null || p.isEffectivelyZero() ? null : p.snapshot(Minecraft.getInstance().getFrameTime());
    }

    public static int segmentForBone(String name) {
        if (name == null) return -1;
        String n = name.toLowerCase(Locale.ROOT);
        if (n.matches("body_tail[0-9]*")) n = n.substring(5);
        try {
            int i = n.equals("tail") ? 1 : n.matches("tail[0-9]+") ? Integer.parseInt(n.substring(4)) :
                    n.matches("ysmglowtail[0-9]+") ? Integer.parseInt(n.substring(11)) - 63 : -1;
            return i > 0 ? (i - 1) % 7 : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static float weightForBone(String name) {
        int i = segmentForBone(name);
        return TailSpringMath.weight(i);
    }

    public static boolean isPointerOverTail() {
        return pointerOverTail;
    }

    public static boolean isGrabbed() {
        return grabbed;
    }

    public static boolean isOverstretchActive() {
        return overstretchActive;
    }

    public static long interactionStartTime() {
        return interactionStartTime;
    }

    public record PoseSnapshot(float[] yaw, float[] pitch) {
        public float yawForSegment(int segment) {
            return yaw[Math.min(segment, yaw.length - 1)];
        }

        public float pitchForSegment(int segment) {
            return pitch[Math.min(segment, pitch.length - 1)];
        }
    }

    private static final class SmoothedPose {
        private float targetYaw;
        private float targetPitch;
        private final float[] currentYaw = new float[TailSpringMath.SEGMENTS];
        private final float[] currentPitch = new float[TailSpringMath.SEGMENTS];
        private final float[] previousYaw = new float[TailSpringMath.SEGMENTS];
        private final float[] previousPitch = new float[TailSpringMath.SEGMENTS];
        private final float[] velocityYaw = new float[TailSpringMath.SEGMENTS];
        private final float[] velocityPitch = new float[TailSpringMath.SEGMENTS];
        private boolean holding;
        private boolean frozen;
        private boolean interactionActive;
        private boolean sittingBase;

        private void setInteraction(boolean interactionActive, boolean sittingBase) {
            this.interactionActive = interactionActive;
            this.sittingBase = interactionActive && sittingBase;
        }

        private void setTarget(float yaw, float pitch, boolean holding) {
            targetYaw = Float.isFinite(yaw) ? Mth.clamp(yaw, -MAX_TAIL_YAW, MAX_TAIL_YAW) : 0;
            targetPitch = Float.isFinite(pitch)
                    ? Mth.clamp(pitch, MIN_TAIL_PITCH, MAX_TAIL_PITCH) : 0;
            this.holding = holding;
        }

        private void tick() {
            alignPrevious();
            if (frozen) return;
            TailSpringMath.advancePair(
                    currentYaw, velocityYaw, targetYaw, currentPitch, velocityPitch, targetPitch, holding);
        }

        private boolean isEffectivelyZero() {
            for (int i = 0; i < TailSpringMath.SEGMENTS; i++) {
                if (currentYaw[i] != 0 || currentPitch[i] != 0 || previousYaw[i] != 0 || previousPitch[i] != 0)
                    return false;
            }
            return true;
        }

        private boolean canDiscard() {
            return !frozen && !interactionActive && !holding && isEffectivelyZero();
        }

        private void alignPrevious() {
            System.arraycopy(currentYaw, 0, previousYaw, 0, currentYaw.length);
            System.arraycopy(currentPitch, 0, previousPitch, 0, currentPitch.length);
        }

        private PoseSnapshot snapshot(float partial) {
            float[] yaw = new float[currentYaw.length], pitch = new float[currentPitch.length];
            for (int i = 0; i < yaw.length; i++) {
                yaw[i] = TailGrabMath.interpolate(previousYaw[i], currentYaw[i], partial);
                pitch[i] = TailGrabMath.interpolate(previousPitch[i], currentPitch[i], partial);
            }
            return new PoseSnapshot(yaw, pitch);
        }
    }
}
