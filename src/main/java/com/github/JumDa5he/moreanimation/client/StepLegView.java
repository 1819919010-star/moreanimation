package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 原版皮肤依次取大腿、小腿、鞋底对应的纹理行。两种视角都从真实髋关节向同一个世界落点求解。 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class StepLegView {
    private static final ModelPart[][] SKIN = new ModelPart[4][3];
    private final ModelPart leg, pants;
    private final boolean left, outer;
    private final Vector3f hip, knee, ankle;
    private final RenderType type;
    private final PartPose pose;
    private final float scale, shoePitch;

    private StepLegView(AbstractClientPlayer player, ModelPart leg, ModelPart pants, FootGoal goal, Matrix4f world,
                        Vec3 origin, Vector3f hip) {
        this.leg = leg;
        this.pants = pants;
        this.hip = hip;
        left = goal.left();
        outer = pants == null ? player.isModelPartShown(left ? PlayerModelPart.LEFT_PANTS_LEG : PlayerModelPart.RIGHT_PANTS_LEG)
                : pants.visible;
        type = RenderType.entityTranslucent(player.getSkin().texture());
        pose = leg == null ? null : leg.storePose();
        scale = leg == null ? 1 : leg.yScale;
        Vector3f base = world.transformPosition(new Vector3f(hip));
        Vec3 joint = origin.add(base.x, base.y, base.z);
        double unit = world.transformDirection(new Vector3f(0, 1, 0)).length() / 16;
        var facing = world.transformDirection(new Vector3f(0, 0, -1)).normalize();
        Vec3 forward = new Vec3(facing.x, 0, facing.z).normalize();
        var shoe = goal.vanilla(joint.add(0, -12 * unit, 0), forward, unit);
        shoePitch = shoe.pitch();
        Vec3 foot = shoe.sole().add(0, 2 * unit, 0);
        Vec3 mid = goal.knee(joint, foot, forward, 6 * unit, 4 * unit);
        Matrix4f inverse = world.invert();
        knee = inverse.transformPosition(mid.subtract(origin).toVector3f());
        ankle = inverse.transformPosition(foot.subtract(origin).toVector3f());
    }

    static StepLegView prepare(AbstractClientPlayer player, PlayerModel<?> skin, PoseStack stack, float partial) {
        var goal = TailStepClient.goal(player, partial);
        if (goal == null || player.isInvisible() || player.isSpectator()) return null;
        if (skin != null && Minecraft.getInstance().getCameraEntity() == player
                && Minecraft.getInstance().options.getCameraType().isFirstPerson()) return null;
        var origin = player.getPosition(partial);
        var world = new Matrix4f();
        if (!StandingHandRenderSpace.modelRelativeToWorld(stack.last().pose(), origin, world)) return null;
        boolean left = goal.left();
        ModelPart leg = skin == null ? null : left ? skin.leftLeg : skin.rightLeg;
        ModelPart pants = skin == null ? null : left ? skin.leftPants : skin.rightPants;
        if (leg != null && !leg.visible) return null;
        var hip = leg == null ? new Vector3f(left ? 1.9f : -1.9f, 12, 0) : new Vector3f(leg.x, leg.y, leg.z);
        var view = new StepLegView(player, leg, pants, goal, world, origin, hip.div(16));
        if (!view.ankle.isFinite() || !view.knee.isFinite()) return null;
        if (leg != null) leg.visible = pants.visible = false;
        return view;
    }

    private static ModelPart skin(boolean left, boolean layer, int part) {
        var row = SKIN[(left ? 2 : 0) + (layer ? 1 : 0)];
        if (row[part] == null) {
            var mesh = new MeshDefinition();
            int u = left && !layer ? 16 : 0;
            int v = left ? 48 : layer ? 32 : 16;
            int from = part == 0 ? 0 : part == 1 ? 6 : 10;
            int length = part == 0 ? 6 : part == 1 ? 4 : 2;
            mesh.getRoot().addOrReplaceChild("leg", CubeListBuilder.create().texOffs(u, v + from)
                    .addBox(-2, 0, -2, 4, length, 4, new CubeDeformation(layer ? .25f : 0)), PartPose.ZERO);
            row[part] = LayerDefinition.create(mesh, 64, 64).bakeRoot().getChild("leg");
        }
        return row[part];
    }

    private void segment(PoseStack stack, VertexConsumer vertices, int light, int part, Vector3f start, Vector3f end) {
        stack.pushPose();
        try {
            stack.translate(start.x, start.y, start.z);
            if (part == 2 && shoePitch != 0) stack.mulPose(new Quaternionf().rotationX(shoePitch));
            if (end != null) {
                var delta = new Vector3f(end).sub(start);
                float length = delta.length();
                if (length < 1.e-5f) return;
                stack.mulPose(new Quaternionf().rotationTo(0, 1, 0, delta.x, delta.y, delta.z));
                stack.scale(1, length * 16 / (part == 0 ? 6 : 4), 1);
            }
            skin(left, false, part).render(stack, vertices, light, OverlayTexture.NO_OVERLAY);
            if (outer) skin(left, true, part).render(stack, vertices, light, OverlayTexture.NO_OVERLAY);
        } finally {
            stack.popPose();
        }
    }

    void draw(PoseStack stack, MultiBufferSource buffers, int light) {
        restore();
        var vertices = buffers.getBuffer(type);
        segment(stack, vertices, light, 0, hip, knee);
        segment(stack, vertices, light, 1, knee, ankle);
        segment(stack, vertices, light, 2, ankle, null);
        // 后续盔甲层仍读取原版单段腿，让它沿髋到鞋底的方向覆盖。
        if (leg != null) {
            var axis = new Vector3f(ankle).add(0, .125f, 0).sub(hip);
            float length = axis.length();
            var rot = BoneAngles.zyx(new Quaternionf().rotationTo(0, 1, 0, axis.x, axis.y, axis.z), axis);
            leg.setRotation(rot.x, rot.y, rot.z);
            leg.yScale = length / .75f;
        }
    }

    void restore() {
        if (leg == null) return;
        leg.visible = true;
        pants.visible = outer;
        leg.loadPose(pose);
        leg.yScale = scale;
    }

    @SubscribeEvent
    public static void first(RenderLevelStageEvent event) {
        if (!TailStepClient.active() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        // 第一人称总是补画原版皮肤腿，包括启用了第三人称自定义模型的玩家。
        if (player == null || !StandingHandRenderSpace.worldPass() || !mc.options.getCameraType().isFirstPerson() || event.getCamera().getEntity() != player
                || !TailStepClient.stepping(player)) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var stack = event.getPoseStack();
        var delta = player.getPosition(partial).subtract(event.getCamera().getPosition());
        stack.pushPose();
        try {
            stack.translate(delta.x, delta.y, delta.z);
            float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
            stack.mulPose(new Quaternionf().rotationY((float) -Math.toRadians(yaw)).rotateX((float) Math.PI));
            stack.scale(.9375f, .9375f, .9375f);
            stack.translate(0, -1.501, 0);
            var view = prepare(player, null, stack, partial);
            if (view == null) return;
            var buffers = mc.renderBuffers().bufferSource();
            view.draw(stack, buffers, mc.getEntityRenderDispatcher().getPackedLightCoords(player, partial));
            buffers.endBatch(view.type);
        } finally {
            stack.popPose();
        }
    }
}
