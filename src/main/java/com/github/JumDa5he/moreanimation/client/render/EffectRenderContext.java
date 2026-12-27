package com.github.JumDa5he.moreanimation.client.render;

import com.github.JumDa5he.moreanimation.client.InteractionBoneSnapshot;
import com.github.JumDa5he.moreanimation.client.PlayerArmPass;
import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmRenderPass;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * 只发布世界主视图中正在提交的实体；嵌套预览有独立的调用范围。
 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class EffectRenderContext {
    private static long frame;
    private static Entity pending, current;
    private static PoseStack.Pose entryPose;
    private static Vec3 stageCamera;
    private static Vec3 entityCamera;
    private static final PoseStack WORLD_STACK = new PoseStack();

    private EffectRenderContext() {
    }

    public static long frame() {
        return frame;
    }

    public static void beginFrame() {
        if (!shadowPass()) frame++;
    }

    @SubscribeEvent
    public static void stage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) stageCamera = event.getCamera().getPosition();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) stageCamera = null;
    }

    @SubscribeEvent
    public static void endFrame(RenderFrameEvent.Post event) {
        pending = current = null;
        stageCamera = entityCamera = null;
        entryPose = null;
        PlayerArmPass.endFrame();
        InteractionBoneSnapshot.clear();
        YsmRenderPass.endFrame();
        CollisionModelOverlay.endFrame();
    }

    public static void worldEntity(Entity entity, double x, double y, double z,
                                   MultiBufferSource buffers, PoseStack stack, Runnable draw) {
        Entity outer = pending;
        PoseStack.Pose previous = entryPose;
        Vec3 previousCamera = entityCamera;
        pending = buffers instanceof OutlineBufferSource || shadowPass() ? null : entity;
        entryPose = stack.last();
        Vec3 camera = stageCamera;
        entityCamera = camera != null && camera.x == x && camera.y == y && camera.z == z ? camera : new Vec3(x, y, z);
        try {
            draw.run();
        } finally {
            entityCamera = previousCamera;
            entryPose = previous;
            pending = outer;
        }
    }

    public static void dispatch(Entity entity, Runnable draw) {
        Entity previous = current;
        current = pending == entity ? entity : null;
        pending = null;
        try {
            draw.run();
        } finally {
            current = previous;
        }
    }

    public static boolean mainEntity(Entity entity) {
        return entity != null && current == entity && entity.level() == Minecraft.getInstance().level
                && !entity.isRemoved() && entity.level().getEntity(entity.getId()) == entity;
    }

    public static boolean mainMaid(int entityId) {
        return current instanceof EntityMaid maid && maid.getId() == entityId && mainEntity(maid);
    }

    public static boolean accepts(EntityMaid maid, MultiBufferSource buffers) {
        return buffers != null && !(buffers instanceof OutlineBufferSource) && mainEntity(maid);
    }

    public static PoseStack.Pose viewPose() {
        return entryPose;
    }

    public static PoseStack worldStack() {
        WORLD_STACK.last().pose().set(entryPose.pose());
        WORLD_STACK.last().normal().set(entryPose.normal());
        return WORLD_STACK;
    }

    public static boolean shadowPass() {
        return IrisShadow.active();
    }

    public static boolean worldPass() {
        return entityCamera != null || stageCamera != null;
    }

    public static Vec3 camera() {
        if (entityCamera != null) return entityCamera;
        return stageCamera != null ? stageCamera : Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
    }

    public static boolean modelRelativeToWorld(Matrix4fc model, Vec3 origin, Matrix4f output) {
        return worldPass() && RenderCoordinates.relative(camera(), model, origin, output);
    }

    public static Vec3 world(Vector3f rendered) {
        return RenderCoordinates.world(camera(), rendered);
    }

    public static Vector3f rendered(Vec3 world) {
        return RenderCoordinates.rendered(camera(), world);
    }
}
