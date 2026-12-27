package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.hand.client.HandPairView;
import com.github.JumDa5he.moreanimation.collision.client.HandLinkIk;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmStandingHandPose;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 两种视角共用玩家皮肤与世界空间的肩肘腕。只有本帧成功绘制双手才接管原版手持层。
 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class StandingHandView {
    private static StandingHandClient.State rendered;
    private static final Skin[] SKINS = new Skin[4];

    private record Skin(ModelPart upper, ModelPart lower, ModelPart coat, ModelPart cuff) {
        private Skin(boolean left, boolean slim) {
            this(part(left, slim, false, false), part(left, slim, true, false),
                    part(left, slim, false, true), part(left, slim, true, true));
        }

        private static ModelPart part(boolean left, boolean slim, boolean forearm, boolean sleeve) {
            MeshDefinition mesh = new MeshDefinition();
            int u = left ? (sleeve ? 48 : 32) : 40;
            int v = left ? 48 : (sleeve ? 32 : 16);
            int width = slim ? 3 : 4;
            mesh.getRoot().addOrReplaceChild("segment", CubeListBuilder.create()
                    .texOffs(u, v + (forearm ? 6 : 0))
                    .addBox(-width * .5f, forearm ? 0 : -2, -2, width, 6, 4,
                            new CubeDeformation(sleeve ? .25f : 0)), PartPose.ZERO);
            return LayerDefinition.create(mesh, 64, 64).bakeRoot().getChild("segment");
        }
    }

    private record Arm(Skin skin, boolean sleeve, Vector3f shoulder, Vector3f elbow, Vector3f end) {
        private Quaternionf upperRotation() {
            var axis = new Vector3f(elbow).sub(shoulder).normalize();
            return new Quaternionf().rotationTo(0, 1, 0, axis.x, axis.y, axis.z);
        }

        private void draw(PoseStack stack, VertexConsumer vertices, int light) {
            var axis = new Vector3f(elbow).sub(shoulder).normalize();
            var q = upperRotation();
            segment(stack, vertices, light, shoulder, q, skin.upper, skin.coat);
            var direction = new Vector3f(end).sub(elbow).normalize();
            var bend = new Quaternionf().rotationTo(axis, direction).mul(q);
            segment(stack, vertices, light, elbow, bend, skin.lower, skin.cuff);
        }

        private void segment(PoseStack stack, VertexConsumer vertices, int light, Vector3f pivot,
                             Quaternionf q, ModelPart inner, ModelPart outer) {
            stack.pushPose();
            try {
                stack.translate(pivot.x, pivot.y, pivot.z);
                stack.mulPose(q);
                inner.render(stack, vertices, light, OverlayTexture.NO_OVERLAY);
                if (sleeve) outer.render(stack, vertices, light, OverlayTexture.NO_OVERLAY);
            } finally {
                stack.popPose();
            }
        }
    }

    public static final class Draw {
        private final Arm left, right;
        private final RenderType type;
        private PartPose originalLeft, originalRight;

        private Draw(AbstractClientPlayer player, Arm left, Arm right) {
            this.left = left;
            this.right = right;
            type = RenderType.entityTranslucent(player.getSkin().texture());
        }

        public void draw(PoseStack stack, MultiBufferSource buffers, int light) {
            VertexConsumer vertices = buffers.getBuffer(type);
            left.draw(stack, vertices, light);
            right.draw(stack, vertices, light);
        }

        /**
         * 胸甲的肩甲层会从玩家模型复制上臂角度，在该玩家绘制结束后恢复。
         */
        public void fitArmor(PlayerModel<?> model) {
            originalLeft = model.leftArm.storePose();
            originalRight = model.rightArm.storePose();
            var angle = BoneAngles.zyx(left.upperRotation(), new Vector3f());
            model.leftArm.setRotation(angle.x, angle.y, angle.z);
            BoneAngles.zyx(right.upperRotation(), angle);
            model.rightArm.setRotation(angle.x, angle.y, angle.z);
        }

        public void restoreArmor(PlayerModel<?> model) {
            if (originalLeft != null) model.leftArm.loadPose(originalLeft);
            if (originalRight != null) model.rightArm.loadPose(originalRight);
        }

        public void arms(PlayerModel<?> model, boolean visible) {
            model.leftArm.visible = model.rightArm.visible = visible;
            model.leftSleeve.visible = visible && left.sleeve;
            model.rightSleeve.visible = visible && right.sleeve;
        }
    }

    private static Vector3f modelPoint(Matrix4f inverse, Vec3 origin, Vec3 p) {
        return inverse.transformPosition(new Vector3f((float) (p.x - origin.x), (float) (p.y - origin.y),
                (float) (p.z - origin.z)));
    }

    private static Arm arm(StandingHandPose hands, HandPairView.Frame pair,
                           AbstractClientPlayer player, PlayerModel<?> model,
                           Vec3 origin, Matrix4f toWorld, Matrix4f inverse, double scale, Vec3 forward,
                           boolean left, boolean slim, float contact) {
        ModelPart upper = model == null ? null : (left ? model.leftArm : model.rightArm);
        boolean sleeve = model == null
                ? player.isModelPartShown(left ? PlayerModelPart.LEFT_SLEEVE : PlayerModelPart.RIGHT_SLEEVE)
                : (left ? model.leftSleeve : model.rightSleeve).visible;
        int sign = left ? 1 : -1;
        float x = (upper == null ? sign * 5 : upper.x) + sign * (slim ? .5f : 1);
        // 原版站立时 setupAnim 会把两种皮肤的上臂高度都重置为 2。
        float y = upper == null ? 2 : upper.y;
        Vector3f pivot = new Vector3f(x, y, upper == null ? 0 : upper.z).div(16);
        Vector3f delta = toWorld.transformPosition(new Vector3f(pivot));
        Vec3 shoulder = origin.add(delta.x, delta.y, delta.z);
        long now = player.level().getGameTime();
        if (pair == null) hands.measure(left, shoulder, .625 * scale, now);
        Vec3 goal = pair == null ? hands.target(left, now, forward) : pair.wrist(left);
        if (goal == null) goal = origin.add(0, 1.18, 0).add(forward.scale(.47))
                .add(HandLinkIk.left(forward).scale(sign * .22));
        Vec3 rest = shoulder.add(0, -.622 * scale, 0).add(forward.scale(.03));
        var pose = hands.solve(shoulder, rest.lerp(goal, contact), .25 * scale, .375 * scale, forward, left);
        if (pose == null) return null;
        int index = (slim ? 2 : 0) + (left ? 0 : 1);
        if (SKINS[index] == null) SKINS[index] = new Skin(left, slim);
        return new Arm(SKINS[index], sleeve, pivot, modelPoint(inverse, origin, pose.elbow()),
                modelPoint(inverse, origin, pose.palm()));
    }

    private static Draw prepare(StandingHandClient.State s, AbstractClientPlayer player,
                                PlayerModel<?> model, PoseStack stack, float partial) {
        Matrix4f toWorld = new Matrix4f();
        Vec3 origin = player.getPosition(partial);
        if (!StandingHandRenderSpace.modelRelativeToWorld(stack.last().pose(), origin, toWorld)) return null;
        double scale = toWorld.transformDirection(new Vector3f(0, 1, 0)).length();
        if (!(scale > .1 && scale < 4)) return null;
        var inverse = new Matrix4f(toWorld).invert();
        var gesture = s == null ? HandPairView.get(player) : null;
        if (s == null && gesture == null) return null;
        var pair = gesture == null ? null : gesture.frame(player, partial);
        var hands = pair == null ? s.hands : gesture.arms;
        Vec3 forward = pair == null ? HandLinkIk.forward(s.packet.yaw()) : pair.forward();
        float contact = pair == null ? StandingHandPose.contact(s, partial) : 1;
        boolean slim = player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
        var left = arm(hands, pair, player, model, origin, toWorld, inverse, scale, forward, true, slim, contact);
        var right = arm(hands, pair, player, model, origin, toWorld, inverse, scale, forward, false, slim, contact);
        return left == null || right == null ? null : new Draw(player, left, right);
    }

    public static Draw third(AbstractClientPlayer player, PlayerModel<?> model, PoseStack stack, float partial) {
        var s = StandingHandClient.state(player.getUUID());
        if ((s == null ? !HandPairView.active(player) : s.packet.phase() < 1)
                || !EffectRenderContext.mainEntity(player) || !model.leftArm.visible || !model.rightArm.visible
                || player.isSpectator() || player.isInvisible()) return null;
        var mc = Minecraft.getInstance();
        if (mc.getCameraEntity() == player && mc.options.getCameraType().isFirstPerson()) return null;
        return prepare(s, player, model, stack, partial);
    }

    @SubscribeEvent
    public static void frame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre e) {
        PlayerArmPass.endFrame();
        rendered = null;
    }

    @SubscribeEvent
    public static void first(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || EffectRenderContext.shadowPass()) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.options.hideGui || !mc.options.getCameraType().isFirstPerson()
                || e.getCamera().getEntity() != player || player.isInvisible() || player.isSpectator()) return;
        var s = StandingHandClient.state(player.getUUID());
        if (s == null || s.packet.phase() < 1 || YsmStandingHandPose.customPlayer(player)) return;
        PoseStack stack = e.getPoseStack();
        float partial = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 pos = player.getPosition(partial).subtract(e.getCamera().getPosition());
        stack.pushPose();
        try {
            stack.translate(pos.x, pos.y, pos.z);
            stack.mulPose(new Quaternionf().rotationY((float) -Math.toRadians(s.packet.yaw())).rotateX((float) Math.PI));
            stack.scale(.9375f, .9375f, .9375f);
            stack.translate(0, -1.501, 0);
            var draw = prepare(s, player, null, stack, partial);
            if (draw == null) return;
            var buffers = mc.renderBuffers().bufferSource();
            draw.draw(stack, buffers, mc.getEntityRenderDispatcher().getPackedLightCoords(player, partial));
            buffers.endBatch(draw.type);
            rendered = s;
        } finally {
            stack.popPose();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void replace(RenderHandEvent e) {
        var player = Minecraft.getInstance().player;
        if (rendered != null && player != null && rendered == StandingHandClient.state(player.getUUID()))
            e.setCanceled(true);
    }
}
