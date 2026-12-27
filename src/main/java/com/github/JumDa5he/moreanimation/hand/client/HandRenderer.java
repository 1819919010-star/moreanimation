package com.github.JumDa5he.moreanimation.hand.client;

import com.github.JumDa5he.moreanimation.client.FaceInteractionScreen;
import com.github.JumDa5he.moreanimation.core.HandItem;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.JumDa5he.moreanimation.hand.FlickTiming;
import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.github.JumDa5he.moreanimation.hand.HandPoses;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.IOException;

@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class HandRenderer {
    private static final ResourceLocation MODEL = ModResources.id("hand/hand.bbmodel");
    private static final ResourceLocation SKIN = ModResources.id("textures/item/hand_animated.png");
    private static final ResourceLocation LEFT_MODEL = ModResources.id("hand/hand_left.bbmodel");
    private static HandRig rig, leftRig;

    private HandRenderer() {
    }

    @EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
    public static final class Resources {
        @SubscribeEvent
        public static void register(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) manager -> {
                try (var reader = manager.openAsReader(MODEL); var off = manager.openAsReader(LEFT_MODEL)) {
                    rig = new HandRig(reader);
                    leftRig = new HandRig(off);
                } catch (IOException | RuntimeException error) {
                    rig = leftRig = null;
                    LogUtils.getLogger().warn("手部模型读取失败，保留物品原有外观", error);
                }
            });
        }
    }

    private record Sample(HandMotion motion, float time, float weight) {}
    private static final Sample IDLE = new Sample(HandMotion.IDLE, 0, 1);

    private static float ease(float value) {
        float t = Mth.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static Sample sample(Player player, InteractionHand hand, float partial) {
        var state = HandClient.pose(player);
        if (state == null || state.hand() != hand || state.motion().paired()) return IDLE;
        float elapsed = (player.level().getGameTime() - state.start()) + partial;
        if (elapsed < 0) return IDLE;
        var motion = state.motion();
        float weight = ease(elapsed / 3);
        if (motion.slap()) weight = 1;
        else if (state.duration() > 0 && motion != HandMotion.PAT)
            weight *= ease((state.duration() - elapsed) / 3);
        float frame = motion == HandMotion.FLICK ? FlickTiming.frame(elapsed, state.heldTicks()) : elapsed;
        return new Sample(motion, frame / 20, weight);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void firstPerson(RenderHandEvent event) {
        if (rig == null) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || player.isSpectator()) return;
        boolean face = mc.screen instanceof FaceInteractionScreen;
        var hand = event.getHand();
        boolean holding = event.getItemStack().getItem() instanceof HandItem && HandPoses.holding(player);
        if (!holding && !face) return;
        event.setCanceled(true);
        if (HandPairView.get(player) != null) return;
        var sample = sample(player, hand, event.getPartialTick());
        // 玩脸时保留清晰的五官和鼠标落点，只在判定挥掌后显示操作的那一只手。
        if (face && !sample.motion.slap()) return;
        var pose = event.getPoseStack();
        pose.pushPose();
        try {
            boolean left = (player.getMainArm() == HumanoidArm.LEFT) == (hand == InteractionHand.MAIN_HAND);
            HandRig model = left ? leftRig : rig;
            float amount = sample.motion == HandMotion.IDLE ? 0 : sample.weight;
            float raise = sample.motion == HandMotion.PAT ? .06f : 0;
            float x = Mth.lerp(amount, .237f, sample.motion.slap() ? -.015f : sample.motion.selectable() ? .105f : .012f);
            float y = Mth.lerp(amount, -.214f, -.102f + raise);
            float scale = Mth.lerp(amount, .0175f, sample.motion.slap() ? .029f : .0235f);
            float swing = Mth.sin(Mth.sqrt(event.getSwingProgress()) * Mth.PI) * (1 - amount);
            pose.translate((left ? -1 : 1) * (x - swing * .10f), y - event.getEquipProgress() * .38f * (1 - amount),
                    -.56f - swing * .14f);
            pose.mulPose(Axis.XP.rotationDegrees(-12 * (1 - amount)));
            pose.scale(scale, scale, scale);
            model.sample(sample.motion.forSide(left), sample.time, sample.weight);
            draw(model, pose, event.getMultiBufferSource(), event.getPackedLight(), true);
        } finally {
            pose.popPose();
        }
    }

    /** 只接管玩家实际装备的物品，背包、展示框和掉落物仍使用原图标。 */
    public static boolean held(LivingEntity entity, ItemStack stack, boolean left,
                               PoseStack pose, MultiBufferSource buffers, int light) {
        if (rig == null || !(stack.getItem() instanceof HandItem) || !(entity instanceof Player player)
                || !HandPoses.holding(player) || !EffectRenderContext.mainEntity(entity)) return false;
        var hand = left == (player.getMainArm() == HumanoidArm.LEFT) ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        if (!(player.getItemInHand(hand).getItem() instanceof HandItem)) return false;
        if (HandPairView.active(player)) return true;
        var sample = sample(player, hand, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        HandRig model = left ? leftRig : rig;
        model.sample(sample.motion.forSide(left), sample.time, sample.weight);
        // 前臂末端随骨骼运动反算握点，转腕时不让整只手脱离玩家。
        Vector3f grip = model.matrices[model.forearm].transformPosition(0, -22, 0, new Vector3f());
        pose.pushPose();
        try {
            pose.mulPose(Axis.XP.rotationDegrees(24));
            pose.mulPose(Axis.ZP.rotationDegrees(left ? 25 : -25));
            pose.scale(.0195f, .0195f, .0195f);
            pose.translate(-grip.x, -grip.y, -grip.z);
            draw(model, pose, buffers, light, true);
        } finally {
            pose.popPose();
        }
        return true;
    }

    static void flush(MultiBufferSource.BufferSource buffers) {
        buffers.endBatch(RenderType.entityCutoutNoCull(SKIN));
    }

    static boolean ready() {
        return rig != null && leftRig != null;
    }

    static Vector3f wrist(HandMotion motion, float time, boolean left) {
        HandRig model = left ? leftRig : rig;
        model.sample(motion, time, 1);
        return model.matrices[model.forearm].getTranslation(new Vector3f());
    }

    static void pair(HandMotion motion, float time, PoseStack pose, MultiBufferSource buffers, int light, boolean first) {
        rig.sample(motion, time, 1);
        leftRig.sample(motion, time, 1);
        draw(rig, pose, buffers, light, first);
        draw(leftRig, pose, buffers, light, first);
    }

    static void icon(GuiGraphics gui, HandMotion gesture, float cx, float cy, float span, boolean left) {
        if (!ready()) return;
        HandRig model = left && !gesture.paired() ? leftRig : rig;
        var bounds = model.preview(gesture);
        if (gesture.paired()) bounds = bounds.union(leftRig.preview(gesture));
        PoseStack pose = gui.pose();
        pose.pushPose();
        try {
            pose.translate(cx, cy, 35);
            float scale = span / Math.max(bounds.right() - bounds.left(), bounds.top() - bounds.bottom());
            pose.scale(scale, scale, scale);
            pose.last().pose().scale(1, -1, 1);
            pose.last().normal().scale(1, -1, 1);
            pose.translate(-(bounds.left() + bounds.right()) / 2, -(bounds.bottom() + bounds.top()) / 2, 0);
            draw(model, pose, gui.bufferSource(), LightTexture.FULL_BRIGHT, false);
            if (gesture.paired()) draw(leftRig, pose, gui.bufferSource(), LightTexture.FULL_BRIGHT, false);
        } finally {
            pose.popPose();
        }
    }

    private static void draw(HandRig rig, PoseStack pose, MultiBufferSource buffers, int light, boolean arm) {
        var consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(SKIN));
        var position = new Matrix4f();
        var normal = new Matrix3f();
        var basis = new Matrix3f();
        var direction = new Vector3f();
        for (int i = 0; i < rig.joints.length; i++) {
            if (i == rig.forearm && !arm) continue;
            float[] data = rig.joints[i].vertices();
            if (data.length == 0) continue;
            position.set(pose.last().pose()).mul(rig.matrices[i]);
            normal.set(pose.last().normal()).mul(basis.set(rig.matrices[i]));
            for (int at = 0; at < data.length; at += HandRig.FACE_SIZE) {
                normal.transform(data[at], data[at + 1], data[at + 2], direction);
                for (int v = at + 3; v < at + HandRig.FACE_SIZE; v += 5) {
                    consumer.addVertex(position, data[v], data[v + 1], data[v + 2])
                            .setColor(255, 255, 255, 255).setUv(data[v + 3], data[v + 4])
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                            .setNormal(direction.x, direction.y, direction.z);
                }
            }
        }
    }
}
