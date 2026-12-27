package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.collision.AppendageNames;
import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.network.FaceClickPacket;
import com.github.JumDa5he.moreanimation.compat.network.FaceHitZone;
import com.github.JumDa5he.moreanimation.compat.network.FaceInteractionRequestPacket;
import com.github.JumDa5he.moreanimation.compat.network.FacePoseData;
import com.github.JumDa5he.moreanimation.compat.network.FacePoseUpdatePacket;
import com.github.JumDa5he.moreanimation.compat.network.FaceStrokePacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.compat.network.SessionInput;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmAnimationBridge;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT)
public final class FaceInteractionState {
    private static final double SEARCH_DISTANCE = 6.0;
    private static final float EAR_STRETCH_START = 0.18f;
    private static final float EAR_STRETCH_FULL = 0.42f;
    private static final float OVER_HEAD_YAW = radians(105.0f);
    private static final float OVER_HEAD_PITCH = radians(100.0f);
    private static final float FACE_DAMAGE_ANGLE = radians(65.0f);
    private static final Map<EntityMaid, FaceMotion> POSES = new IdentityHashMap<>();
    private static boolean active;
    private static MaidRef targetRef;
    private static SessionInput.Cursor cursor;
    private static int maidId = -1;
    private static byte grabMode = FacePoseData.NONE;
    private static HoverZone hoverZone = HoverZone.NONE;
    private static boolean faceOverstretch;
    private static double pointerX = 0.5;
    private static double pointerY = 0.5;
    private static double grabX, grabY;
    private static FaceHitProjection.EarReference grabbedEarReference;
    private static int syncTicker;
    private static final double DRAG_THRESHOLD = 0.012;
    private static final long CLICK_MAX_MS = 300;
    private static boolean pointerDown;
    private static HoverZone pressedZone = HoverZone.NONE;
    private static FaceHitZone clickCandidate = FaceHitZone.NONE;
    private static long pressedAt;
    private static double maxTravel;
    private static long lastStrokeSample;
    private static boolean wasSlapping;
    private static final long STROKE_SAMPLE_MS = 20;

    private FaceInteractionState() {
    }

    @SubscribeEvent
    public static void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        while (ClientKeyMappings.FACE_INTERACTION.consumeClick()) {
            if (active) {
                requestStop();
            } else if (mc.screen == null) {
                requestNearestMaid();
            }
        }

        if (active) {
            if (mc.player == null || mc.level == null || !mc.player.isAlive()
                    || !targetRef.in(mc.level) || !(mc.level.getEntity(maidId) instanceof EntityMaid maid) || !targetRef.uuid().equals(maid.getUUID()) || !maid.isAlive()
                    || mc.player.distanceToSqr(maid) > 64.0
                    || !(mc.screen instanceof FaceInteractionScreen)) {
                requestStop();
            } else {
                if (pointerDown && GLFW.glfwGetMouseButton(mc.getWindow().getWindow(),
                        GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) releaseGrab();
                mc.options.keyUp.setDown(false);
                mc.options.keyDown.setDown(false);
                mc.options.keyLeft.setDown(false);
                mc.options.keyRight.setDown(false);
                mc.options.keyJump.setDown(false);
                mc.options.keyShift.setDown(false);
                mc.player.setDeltaMovement(Vec3.ZERO);
                syncLocalPose();
            }
        }

        var iterator = POSES.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var maid = entry.getKey();
            if (mc.level == null || maid.level() != mc.level || maid.isRemoved() || mc.level.getEntity(maid.getId()) != maid) {
                iterator.remove();
                continue;
            }
            FaceMotion pose = entry.getValue();
            pose.tick();
            if (pose.canDiscard()) iterator.remove();
        }
    }

    @SubscribeEvent
    public static void levelUnloaded(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide() && event.getLevel() == Minecraft.getInstance().level) forceClear();
    }

    private static FaceMotion motion(int id, boolean create) {
        if (!create && POSES.isEmpty()) return null;
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(id) instanceof EntityMaid maid) || maid.isRemoved()) return null;
        return create ? POSES.computeIfAbsent(maid, ignored -> new FaceMotion()) : POSES.get(maid);
    }

    @SubscribeEvent
    public static void loggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        forceClear();
    }

    private static void requestNearestMaid() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        List<EntityMaid> maids = new ArrayList<>(mc.level.getEntitiesOfClass(EntityMaid.class,
                mc.player.getBoundingBox().inflate(SEARCH_DISTANCE), EntityMaid::isAlive));
        EntityMaid nearest = maids.stream()
                .filter(maid -> maid.getOwnerUUID() != null
                        && maid.getOwnerUUID().equals(mc.player.getUUID()))
                .min((a, b) -> Double.compare(
                        mc.player.distanceToSqr(a), mc.player.distanceToSqr(b))).orElse(null);
        if (nearest == null) {
            mc.player.displayClientMessage(Component.translatable(maids.isEmpty()
                    ? "message.moreanimation.no_face_target"
                    : "message.moreanimation.face_not_yours"), true);
            return;
        }
        boolean ysmCamera = YsmAnimationBridge.wasRenderedRecently(nearest.getId());
        MoreAnimationNetwork.CHANNEL.sendToServer(
                new FaceInteractionRequestPacket(new MaidRef(nearest), null, ysmCamera));
    }

    public static void beginConfirmed(MaidRef target, UUID token) {
        int entityId = target.id();
        Minecraft mc = Minecraft.getInstance();
        var maid = target.resolve(mc.level);
        if (mc.player == null || maid == null) return;
        if (active) {
            if (cursor.token().equals(token)) return;
            leaveInteraction();
        }
        FaceFraming.begin(entityId, maid.isYsmModel());
        clearPress();
        targetRef = target;
        cursor = new SessionInput.Cursor(token);
        active = true;
        SlapComboHud.clear();
        maidId = entityId;
        grabMode = FacePoseData.NONE;
        hoverZone = HoverZone.NONE;
        faceOverstretch = false;
        pointerX = pointerY = 0.5;
        syncTicker = 0;
        FaceMotion pose = POSES.computeIfAbsent(maid, ignored -> new FaceMotion());
        pose.setInteraction(true);
        pose.setTarget(FacePoseData.zero());
        mc.setScreen(new FaceInteractionScreen(token));
    }

    public static void endConfirmed(UUID token) {
        if (cursor == null || !cursor.token().equals(token)) return;
        leaveInteraction();
        if (Minecraft.getInstance().screen instanceof FaceInteractionScreen screen) screen.closeFromServer();
    }

    static void screenRemoved(UUID token) {
        if (cursor != null && cursor.token().equals(token)) requestStop();
    }

    public static void requestStop() {
        if (!active) return;
        var close = new FaceInteractionRequestPacket(targetRef, cursor.token(), false);
        leaveInteraction();
        if (Minecraft.getInstance().screen instanceof FaceInteractionScreen screen) screen.closeFromServer();
        MoreAnimationNetwork.CHANNEL.sendToServer(close);
    }

    private static void leaveInteraction() {
        FaceFraming.end();
        clearPress();
        FaceMotion pose = wantsAnchors(maidId) ? motion(maidId, false) : null;
        if (pose != null) {
            pose.setInteraction(false);
            pose.setTarget(FacePoseData.zero());
        }
        FaceHitProjection.clear();
        SlapComboHud.clear();
        active = false;
        maidId = -1;
        targetRef = null;
        cursor = null;
        grabMode = FacePoseData.NONE;
        hoverZone = HoverZone.NONE;
        faceOverstretch = false;
    }

    private static void forceClear() {
        active = false;
        leaveInteraction();
        POSES.clear();
    }

    public static void receiveSlap(int entityId) {
        if (wantsAnchors(entityId)) SlapComboHud.confirm();
    }

    public static boolean beginGrab(double mouseX, double mouseY) {
        updatePointer(mouseX, mouseY);
        if (!active || pointerDown || hoverZone == HoverZone.NONE) return false;
        FaceFraming.lock();
        pointerDown = true;
        pressedZone = hoverZone;
        pressedAt = Util.getMillis();
        maxTravel = 0;
        grabX = pointerX;
        grabY = pointerY;
        if (pressedZone == HoverZone.FACE) sendStroke(FaceStrokePacket.START);
        grabbedEarReference = FaceHitProjection.earReference(maidId, pressedZone == HoverZone.LEFT_EAR);
        FaceHitProjection.Hit hit = projectedHit();
        clickCandidate = pressedZone == HoverZone.FACE ? hit.zone() : FaceHitZone.NONE;
        if (clickCandidate != FaceHitZone.NONE)
            MoreAnimationNetwork.CHANNEL.sendToServer(new FaceClickPacket(cursor.next(), FaceClickPacket.PRESS, hit.x(), hit.y()));
        return true;
    }

    public static void releaseGrab() {
        finishPress(false);
    }

    public static void releasePointer(double mouseX, double mouseY) {
        if (!pointerDown) return;
        readPointer(mouseX, mouseY);
        recordTravel();
        boolean click = grabMode == FacePoseData.NONE && clickCandidate != FaceHitZone.NONE
                && maxTravel < DRAG_THRESHOLD && Util.getMillis() - pressedAt <= CLICK_MAX_MS;
        finishPress(click);
    }

    private static void finishPress(boolean click) {
        if (!pointerDown && grabMode == FacePoseData.NONE) return;
        if (active && clickCandidate != FaceHitZone.NONE)
            MoreAnimationNetwork.CHANNEL.sendToServer(new FaceClickPacket(cursor.next(),
                    click ? FaceClickPacket.RELEASE : FaceClickPacket.CANCEL, 0, 0));
        clearPress();
        grabMode = FacePoseData.NONE;
        faceOverstretch = false;
        updateTargets(pointerX, pointerY);
        sendPose();
    }

    private static void clearPress() {
        if (pointerDown && pressedZone == HoverZone.FACE && active) sendStroke(FaceStrokePacket.END);
        pointerDown = false;
        pressedZone = HoverZone.NONE;
        clickCandidate = FaceHitZone.NONE;
        maxTravel = 0;
        wasSlapping = false;
    }

    public static boolean isPointerDown() {
        return pointerDown;
    }

    private static void readPointer(double mouseX, double mouseY) {
        Minecraft mc = Minecraft.getInstance();
        pointerX = Mth.clamp(mouseX / Math.max(1.0, mc.getWindow().getGuiScaledWidth()), 0, 1);
        pointerY = Mth.clamp(mouseY / Math.max(1.0, mc.getWindow().getGuiScaledHeight()), 0, 1);
    }

    private static void recordTravel() {
        Minecraft mc = Minecraft.getInstance();
        double aspect = (double) mc.getWindow().getGuiScaledWidth() / Math.max(1, mc.getWindow().getGuiScaledHeight());
        maxTravel = Math.max(maxTravel, Math.hypot((pointerX - grabX) * aspect, pointerY - grabY));
    }

    private static FaceHitProjection.Hit projectedHit() {
        return FaceHitProjection.hit(maidId, pointerX, pointerY);
    }

    public static boolean wantsAnchors(int id) {
        return active && maidId == id && targetRef.resolve(Minecraft.getInstance().level) != null;
    }

    public static FaceHitZone hoveredHitZone() {
        return active ? projectedHit().zone() : FaceHitZone.NONE;
    }

    public static void updatePointer(double mouseX, double mouseY) {
        Minecraft mc = Minecraft.getInstance();
        if (!active) {
            hoverZone = HoverZone.NONE;
            return;
        }
        readPointer(mouseX, mouseY);
        hoverZone = projectedHit().hover();
        if (pointerDown && GLFW.glfwGetMouseButton(mc.getWindow().getWindow(),
                GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) {
            releaseGrab();
            return;
        }
        if (pointerDown && pressedZone == HoverZone.FACE && Util.getMillis() - lastStrokeSample >= STROKE_SAMPLE_MS)
            sendStroke(FaceStrokePacket.MOVE);
        if (pointerDown && grabMode == FacePoseData.NONE) {
            recordTravel();
            if (maxTravel >= DRAG_THRESHOLD) {
                if (clickCandidate != FaceHitZone.NONE)
                    MoreAnimationNetwork.CHANNEL.sendToServer(new FaceClickPacket(cursor.next(), FaceClickPacket.CANCEL, 0, 0));
                clickCandidate = FaceHitZone.NONE;
                grabMode = switch (pressedZone) {
                    case FACE -> FacePoseData.FACE;
                    case LEFT_EAR -> FacePoseData.LEFT_EAR;
                    case RIGHT_EAR -> FacePoseData.RIGHT_EAR;
                    default -> FacePoseData.NONE;
                };
                FaceMotion pose = motion(maidId, false);
                if (pose != null) pose.clearClick();
            }
        }
        updateTargets(pointerX, pointerY);
    }

    private static void updateTargets(double normalizedX, double normalizedY) {
        if (maidId < 0) return;
        FaceMotion state = motion(maidId, false);
        if (state == null) return;
        faceOverstretch = false;
        if (slapPlaying(maidId)) {
            state.clearAll();
            wasSlapping = true;
            clickCandidate = FaceHitZone.NONE;
            return;
        }
        if (wasSlapping) {
            grabX = pointerX;
            grabY = pointerY;
            wasSlapping = false;
        }

        if (!active || grabMode == FacePoseData.NONE) {
            state.setTarget(FacePoseData.zero());
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !targetRef.in(mc.level) || !(mc.level.getEntity(maidId) instanceof EntityMaid maid) || !targetRef.uuid().equals(maid.getUUID()))
            return;
        float aspect = (float) mc.getWindow().getGuiScaledWidth()
                / Math.max(1, mc.getWindow().getGuiScaledHeight());

        float dx = (float) (normalizedX - grabX) * aspect;
        float dy = (float) (grabY - normalizedY);
        float distance = (float) Math.hypot(dx, dy);
        var camera = mc.gameRenderer.getMainCamera();
        Vector3f local = FaceInteractionMath.screenToModel(dx, dy,
                camera.getYRot(), camera.getXRot(), maid.yBodyRot);
        float headYaw, headPitch;
        float headOffsetX = 0, headOffsetY = 0;
        EarTarget left = EarTarget.ZERO, right = EarTarget.ZERO;
        if (grabMode == FacePoseData.FACE) {

            float edgeX = (float) ((normalizedX - grabX) / Math.max(0.05,
                    normalizedX >= grabX ? 1 - grabX : grabX));
            float edgeY = (float) ((grabY - normalizedY) / Math.max(0.05,
                    normalizedY <= grabY ? grabY : 1 - grabY));
            Vector3f faceAxes = FaceInteractionMath.screenToModel(edgeX, edgeY,
                    camera.getYRot(), camera.getXRot(), maid.yBodyRot);
            headYaw = FaceInteractionMath.faceAngle(-faceAxes.x, OVER_HEAD_YAW);
            headPitch = FaceInteractionMath.faceAngle(faceAxes.y, OVER_HEAD_PITCH);
            faceOverstretch = Math.max(Math.abs(headYaw), Math.abs(headPitch)) > FACE_DAMAGE_ANGLE;
        } else {
            float stretch = FaceInteractionMath.smoothRange(distance,
                    EAR_STRETCH_START, EAR_STRETCH_FULL);

            float outward = grabbedEarReference == null ? 0 : grabbedEarReference.outward(normalizedX);


            outward *= FaceInteractionMath.smoothRange(distance, 0, .025f);
            Vector3f swing = FaceInteractionMath.earDelta(local, grabMode == FacePoseData.LEFT_EAR, outward);
            Vector3f offset = FaceInteractionMath.earStretchOffset(swing.x, swing.y, swing.z,
                    stretch * 0.25f);
            EarTarget ear = new EarTarget(swing.y, swing.x, swing.z,
                    offset.x, offset.y, stretch * 0.25f);
            if (grabMode == FacePoseData.LEFT_EAR) left = ear;
            else right = ear;

            headYaw = headPitch = 0;
        }
        state.setTarget(new FacePoseData(grabMode, faceOverstretch,
                headYaw, headPitch, headOffsetX, headOffsetY,
                left.yaw, left.pitch, left.roll, left.offsetX, left.offsetY, left.stretch,
                right.yaw, right.pitch, right.roll, right.offsetX, right.offsetY, right.stretch));
    }

    private static void syncLocalPose() {
        if (slapPlaying(maidId)) {
            FaceMotion pose = motion(maidId, false);
            if (pose != null) pose.clearAll();
        }
        if (++syncTicker < 3) return;
        syncTicker = 0;
        sendPose();
    }

    private static void sendPose() {
        if (maidId < 0) return;
        FaceMotion pose = motion(maidId, false);
        MoreAnimationNetwork.CHANNEL.sendToServer(new FacePoseUpdatePacket(
                cursor.next(), pose == null ? FacePoseData.zero() : pose.target()));
    }

    public static void receiveRemotePose(int entityId, boolean interactionActive, FacePoseData target) {
        if (wantsAnchors(entityId)) return;
        FaceMotion pose = motion(entityId, interactionActive);
        if (pose == null) return;
        pose.setInteraction(interactionActive);
        pose.setTarget(interactionActive ? target : FacePoseData.zero());
    }

    public static void receiveClick(int entityId, FaceHitZone zone) {
        Minecraft mc = Minecraft.getInstance();
        if (zone == FaceHitZone.NONE || mc.level == null || !(mc.level.getEntity(entityId) instanceof EntityMaid maid)
                || !maid.isAlive()) return;
        if (!zone.eye() && (!isInteractionActive(entityId) || wantsAnchors(entityId) && grabMode != FacePoseData.NONE))
            return;
        if (zone.eye() && wantsAnchors(entityId)) {
            clearPress();
            grabMode = FacePoseData.NONE;
        }
        FaceMotion pose = POSES.computeIfAbsent(maid, ignored -> new FaceMotion());
        if (zone.eye()) {
            pose.clearAll();
        }
        pose.click(zone);
    }

    public static boolean isInteractionActive(int entityId) {
        FaceMotion pose = motion(entityId, false);
        return pose != null && pose.interacting();
    }

    public static boolean faceOperationActive(int entityId) {
        FaceMotion pose = motion(entityId, false);
        return pose != null && pose.operating() || slapPlaying(entityId);
    }

    public static PoseSnapshot poseFor(int entityId) {
        FaceMotion pose = motion(entityId, false);
        return pose != null && pose.operating() && !pose.canDiscard() && !slapPlaying(entityId)
                ? pose.snapshot() : null;
    }

    public static float earDepthOffset(EarPoseSnapshot pose) {
        return FaceInteractionMath.earStretchOffset(pose.pitch(), pose.yaw(), pose.roll(), pose.stretch()).z;
    }

    public static boolean ownsEar(int id, int side) {
        FaceMotion pose = motion(id, false);
        return pose != null && pose.holdingEar(side) && (pose.operating() || slapPlaying(id));
    }

    public static int earSide(String boneName) {
        return AppendageNames.earSide(boneName);
    }

    public static float earSegment(String boneName) {
        String normalized = boneName == null ? "" : boneName.toLowerCase(Locale.ROOT)
                .replace("_", "").replace("-", "").replace(".", "");
        if (normalized.contains("tip") || normalized.endsWith("3") || normalized.endsWith("z")) return 1.0f;
        if (normalized.contains("mid") || normalized.endsWith("2")) return 0.55f;
        return 0.0f;
    }

    public static float earRotationWeight(float segment, boolean segmented) {
        if (!segmented) return 1.0f;
        if (segment <= 0.0f) return 0.60f;
        return segment < 1.0f ? 0.25f : 0.35f;
    }

    public static float earPositionWeight(float segment, boolean segmented) {
        if (!segmented) return 0.0f;
        if (segment <= 0.0f) return 0.0f;
        return segment < 1.0f ? 0.25f : 0.5f;
    }

    public static float earStretchWeight(float segment, boolean segmented) {
        if (!segmented) return 0.60f;
        if (segment <= 0.0f) return 0.0f;
        return segment < 1.0f ? 0.45f : 1.0f;
    }

    public static boolean isGrabbed() {
        return grabMode != FacePoseData.NONE;
    }

    /**
     * 返回会话中真正按住的部位，旁观者读取同一份已同步的操作。
     */
    public static byte collisionGrab(int entityId) {
        if (wantsAnchors(entityId)) return grabMode;
        var state = motion(entityId, false);
        return state != null && state.interacting() ? state.target().grabMode() : FacePoseData.NONE;
    }

    public static HoverZone hoverZone() {
        return hoverZone;
    }

    public static boolean isFaceOverstretch() {
        return faceOverstretch;
    }

    public enum HoverZone {NONE, FACE, LEFT_EAR, RIGHT_EAR}

    public record EarPoseSnapshot(float yaw, float pitch, float roll,
                                  float offsetX, float offsetY, float stretch) {
    }

    public record PoseSnapshot(float headYaw, float headPitch, float headOffsetX, float headOffsetY,
                               EarPoseSnapshot left, EarPoseSnapshot right, boolean clickOnly) {
    }

    private record EarTarget(float yaw, float pitch, float roll,
                             float offsetX, float offsetY, float stretch) {
        private static final EarTarget ZERO = new EarTarget(0, 0, 0, 0, 0, 0);
    }

    private static float radians(float degrees) {
        return (float) Math.toRadians(degrees);
    }

    public static boolean slapPlaying(int entityId) {
        var level = Minecraft.getInstance().level;
        return level != null && level.getEntity(entityId) instanceof EntityMaid maid
                && FaceInteractionEvent.controlsFaceBody(maid);
    }

    private static void sendStroke(byte phase) {
        var window = Minecraft.getInstance().getWindow();
        float aspect = (float) window.getGuiScaledWidth() / Math.max(1, window.getGuiScaledHeight());
        MoreAnimationNetwork.CHANNEL.sendToServer(new FaceStrokePacket(cursor.next(), phase,
                (float) pointerX * aspect, (float) pointerY));
        lastStrokeSample = Util.getMillis();
    }
}
