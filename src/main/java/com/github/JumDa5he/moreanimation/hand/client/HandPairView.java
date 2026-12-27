package com.github.JumDa5he.moreanimation.hand.client;

import com.github.JumDa5he.moreanimation.client.StandingHandPose;
import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.JumDa5he.moreanimation.collision.client.HandLinkIk;
import com.github.JumDa5he.moreanimation.compat.network.HandMotionPacket;
import com.github.JumDa5he.moreanimation.compat.event.HeartCircle;
import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.github.JumDa5he.moreanimation.hand.HandPoses;
import net.minecraft.client.Minecraft;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 两个模型共享同一世界坐标系。玩家手臂追随腕点，第一人称与旁观者看见同一个开口。 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class HandPairView {
    private static final Map<UUID, HandPairView> ACTIVE = new HashMap<>();
    // 双手食指下缘与拇指上缘的中点，单位为手模型像素。
    private static final float HEART_Y = 1.34f, HEART_Z = 1.14f;
    private final HandMotionPacket pose;
    public final StandingHandPose arms = new StandingHandPose();
    private Vec3 focus;
    private float focusWeight;
    private long focusTick;
    private Frame frame;
    private long sampled = Long.MIN_VALUE;

    private HandPairView(HandMotionPacket pose) {
        this.pose = pose;
    }

    static void receive(HandMotionPacket pose) {
        if (pose.motion().paired()) ACTIVE.put(pose.player(), new HandPairView(pose));
        else remove(pose.player());
    }

    static void remove(UUID id) {
        ACTIVE.remove(id);
    }

    static void clear() {
        ACTIVE.clear();
    }

    public static boolean any() {
        return !ACTIVE.isEmpty();
    }

    public static HandPairView get(Player player) {
        if (ACTIVE.isEmpty() || !HandRenderer.ready() || !HandPoses.both(player)) return null;
        return ACTIVE.get(player.getUUID());
    }

    public static boolean active(Player player) {
        return get(player) != null && StandingHandRenderSpace.worldPass();
    }

    /** 只在可达范围内给头颈施加约束。站定后轻微转头不会拉长脖子。 */
    public float contact(Player player, Vec3 feet, float partial) {
        if (pose.motion() != HandMotion.HEART) return 0;
        var goal = player.getPosition(partial).add(HandLinkIk.forward(player.getViewYRot(partial)).scale(HeartCircle.STAND));
        double distance = goal.subtract(feet).horizontalDistance();
        float t = Mth.clamp((float) ((.39 - distance) / .32), 0, 1);
        float phase = Mth.clamp((player.level().getGameTime() - pose.start() + partial - 12) / 6, 0, 1);
        return t * t * (3 - 2 * t) * phase;
    }

    public void focus(Vec3 point, float weight, long tick) {
        focus = point;
        focusWeight = weight;
        focusTick = tick;
    }

    public record Frame(HandMotion motion, float time, Vec3 center, Quaternionf orientation,
                        float scale, float offsetY, float offsetZ, Vec3 forward) {
        public Vec3 wrist(boolean left) {
            Vector3f point = HandRenderer.wrist(motion, time, left);
            point.sub(0, offsetY, offsetZ).mul(scale).rotate(orientation);
            return center.add(point.x, point.y, point.z);
        }
    }

    public Frame frame(Player player, float partial) {
        // 同一次世界绘制中，玩家手臂和手部模型必须使用同一个开口与腕点。
        long currentFrame = EffectRenderContext.frame();
        if (frame != null && sampled == currentFrame) return frame;
        sampled = currentFrame;
        long now = player.level().getGameTime();
        float time = Math.max(0, now - pose.start() + partial) / 20f;
        boolean heart = pose.motion() == HandMotion.HEART;
        float yaw = player.getViewYRot(partial);
        Vec3 eye = player.getEyePosition(partial);
        Vec3 toward = Vec3.directionFromRotation(Mth.clamp(player.getViewXRot(partial) + 6, -85, 85), yaw);
        Vec3 center = eye.add(toward.scale(.55));
        if (heart && focus != null && Math.abs(now - focusTick) <= 2) {
            var delta = focus.subtract(eye);
            double distance = delta.length();
            if (distance > .30 && distance < 1.35 && delta.dot(toward) > distance * .5) {
                // 沿眼睛到脸心的射线摆手，给额发和指尖留出空间。
                double reach = Mth.clamp(distance - .132, .36, .58);
                center = center.lerp(eye.add(delta.scale(reach / distance)), focusWeight);
            }
        }
        var axis = center.subtract(eye);
        float pitch = (float) Math.atan2(-axis.y, axis.horizontalDistance());
        float heading = (float) Math.atan2(-axis.x, axis.z);
        var rotation = new Quaternionf().rotationY(Mth.PI - heading).rotateX(-pitch);
        frame = new Frame(pose.motion(), time, center, rotation, heart ? .032f : .028f,
                heart ? HEART_Y : 3.65f, heart ? HEART_Z : 0, HandLinkIk.forward(yaw));
        return frame;
    }

    @SubscribeEvent
    public static void draw(RenderLevelStageEvent event) {
        if (ACTIVE.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || EffectRenderContext.shadowPass() || !HandRenderer.ready()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        var stack = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        boolean rendered = false;
        for (var entry : ACTIVE.entrySet()) {
            var player = mc.level.getPlayerByUUID(entry.getKey());
            if (player == null || !HandPoses.holding(player) || !HandPoses.both(player) || player.isInvisibleTo(mc.player)) continue;
            boolean first = mc.getCameraEntity() == player && mc.options.getCameraType().isFirstPerson();
            if (first ? mc.options.hideGui : !event.getFrustum().isVisible(player.getBoundingBox().inflate(1))) continue;
            Frame f = entry.getValue().frame(player, partial);
            var offset = f.center.subtract(event.getCamera().getPosition());
            stack.pushPose();
            try {
                stack.translate(offset.x, offset.y, offset.z);
                stack.mulPose(f.orientation);
                stack.scale(f.scale, f.scale, f.scale);
                stack.translate(0, -f.offsetY, -f.offsetZ);
                HandRenderer.pair(f.motion, f.time, stack, buffers,
                        mc.getEntityRenderDispatcher().getPackedLightCoords(player, partial), first);
                rendered = true;
            } finally {
                stack.popPose();
            }
        }
        if (rendered) HandRenderer.flush(buffers);
    }
}
