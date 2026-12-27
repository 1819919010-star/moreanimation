package com.github.JumDa5he.moreanimation.facecake;

import com.github.JumDa5he.moreanimation.client.GeckoForm;
import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.JumDa5he.moreanimation.client.tears.TearProfile;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 蛋糕仅使用最终头部矩阵，不持有身体动画、输入或女仆行为。
 */
@Mod.EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class FaceCakeRenderer {
    public static final float FACE_CAKE_WIDTH_SCALE = .90f, FACE_CAKE_HEIGHT_SCALE = .75f, FACE_CAKE_DEPTH_SCALE = .42f;
    public static final float FACE_CAKE_FORWARD_OFFSET = .006f, FACE_CAKE_VERTICAL_OFFSET = -.08f;
    private static final int MAX_SNAPSHOTS = 128, MAX_AGE = 2;
    private static final PoseStack WORK = new PoseStack();
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static final Vector3f POINT = new Vector3f();
    private static final Map<UUID, Snapshot> SNAPSHOTS = new HashMap<>();
    private static long frame;
    private static boolean entityPass;

    private static final class Snapshot {
        final EntityMaid maid;
        final Object runtime, revision, texture;
        final String backend, model, ysmModel, ysmTexture;
        final int form;
        final boolean ysm;
        final TearProfile.Face face;
        final Matrix4f local;
        final Matrix4f head = new Matrix4f();
        Vec3 center;
        long tick, frame = -1, drawn = -1;
        boolean valid, warned;

        Snapshot(EntityMaid maid, String backend, Object runtime, Object revision, Object texture, TearProfile.Face face) {
            this.maid = maid;
            this.backend = backend;
            this.runtime = runtime;
            this.revision = revision;
            this.texture = texture;
            this.face = face;
            model = maid.getModelId();
            ysmModel = maid.getYsmModelId();
            ysmTexture = maid.getYsmModelTexture();
            ysm = maid.isYsmModel();
            form = MaidAnimationData.formMode(maid);
            local = local(face);
        }

        boolean current(EntityMaid maid) {
            return this.maid == maid && maid.level() == Minecraft.getInstance().level && maid.isAlive() && !maid.isRemoved()
                    && model.equals(maid.getModelId()) && ysm == maid.isYsmModel() && ysmModel.equals(maid.getYsmModelId())
                    && ysmTexture.equals(maid.getYsmModelTexture()) && form == MaidAnimationData.formMode(maid);
        }
    }

    private FaceCakeRenderer() {
    }

    public static void clear() {
        SNAPSHOTS.clear();
        entityPass = false;
        FaceCakeAnchors.clear();
    }

    public static void forget(UUID maid) {
        SNAPSHOTS.remove(maid);
    }

    public static boolean available(EntityMaid maid) {
        Snapshot s = SNAPSHOTS.get(maid.getUUID());
        return s != null && s.valid && s.current(maid) && !maid.isInvisible() && maid.level().getGameTime() - s.tick >= 0 && maid.level().getGameTime() - s.tick <= MAX_AGE;
    }

    public static Vec3 freshFaceCenter(EntityMaid maid) {
        return available(maid) ? SNAPSHOTS.get(maid.getUUID()).center : null;
    }

    public static boolean accepts(EntityMaid maid, MultiBufferSource buffers) {
        var mc = Minecraft.getInstance();
        return entityPass && StandingHandRenderSpace.worldPass() && maid.level() == mc.level && maid.isAlive() && !maid.isRemoved()
                && !maid.isInvisible() && !GeckoForm.foxVisible(maid) && buffers == mc.renderBuffers().bufferSource()
                && mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(maid.position()) <= 4096
                && PROJECTION.equals(RenderSystem.getProjectionMatrix(), .0001f) && FaceCakeClient.wantsAnchors(maid);
    }

    /**
     * 输入和事件粒子只读这一份新鲜快照；局部变换按模型修订缓存，世界位置从未作为附着来源。
     */
    public static void capture(EntityMaid maid, String backend, Object runtime, Object revision, Object texture,
                               TearProfile.Face face, Matrix4f head, MultiBufferSource buffers, int light) {
        if (!accepts(maid, buffers) || maid.isYsmModel() != backend.equals("ysm")) return;
        Snapshot s = SNAPSHOTS.get(maid.getUUID());
        if (s == null || !s.current(maid) || s.runtime != runtime || s.revision != revision || !Objects.equals(s.texture, texture) || s.face != face) {
            if (SNAPSHOTS.size() >= MAX_SNAPSHOTS) SNAPSHOTS.clear();
            s = new Snapshot(maid, backend, runtime, revision, texture, face);
            SNAPSHOTS.put(maid.getUUID(), s);
        }
        if (s.frame == frame) return;
        s.frame = frame;
        s.tick = maid.level().getGameTime();
        s.valid = false;
        if (s.local == null || head == null || !head.isFinite() || head.determinant3x3() <= 1e-8f) {
            warn(s);
            return;
        }
        float sx = head.getColumn(0, POINT).length(), sy = head.getColumn(1, POINT).length(), sz = head.getColumn(2, POINT).length();
        if (!Float.isFinite(sx + sy + sz) || sx < .02f || sy < .02f || sz < .02f || sx > 6 || sy > 6 || sz > 6) {
            warn(s);
            return;
        }
        float worldWidth = sx * face.width() / 16f, worldHeight = sy * face.height() / 16f;
        if (worldWidth < .04f || worldHeight < .04f || worldWidth > 2 || worldHeight > 2) {
            warn(s);
            return;
        }
        s.center = StandingHandRenderSpace.world(head.transformPosition(POINT.set(face.x() / 16f, face.y() / 16f + FACE_CAKE_VERTICAL_OFFSET * face.height() / 16f, face.z() / 16f - FACE_CAKE_FORWARD_OFFSET)));
        if (s.center.distanceToSqr(maid.position()) > 25) {
            warn(s);
            return;
        }
        s.valid = true;
        s.head.set(head);
    }

    /**
     * 主模型完成顶点写入后才切换材质缓冲，避免使原渲染器持有的顶点消费者失效。
     */
    public static void draw(EntityMaid maid, MultiBufferSource buffers, int light) {
        if (!accepts(maid, buffers)) return;
        Snapshot s = SNAPSHOTS.get(maid.getUUID());
        if (s == null || !s.valid || s.frame != frame || s.drawn == frame || !s.current(maid)) return;
        s.drawn = frame;
        if (FaceCakeClient.has(maid)) {
            WORK.last().pose().set(s.head).mul(s.local);
            WORK.last().normal().set(WORK.last().pose()).invert().transpose();
            FaceCakeModelCache.draw(FaceCakeClient.stage(maid), WORK.last(), buffers.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS)), light);
        }
        if (FaceCakeClient.debug()) debug(s, s.head, buffers);
    }

    private static Matrix4f local(TearProfile.Face face) {
        if (face == null) return null;
        float width = face.width() / 16f, height = face.height() / 16f;
        if (!Float.isFinite(width + height + face.x() + face.y() + face.z()) || width < .08f || height < .08f || width > 1.5f || height > 1.5f)
            return null;
        float x = Math.min(1.3f, Math.max(.07f, width * FACE_CAKE_WIDTH_SCALE)) / .875f;
        float z = Math.min(1.1f, Math.max(.06f, height * FACE_CAKE_HEIGHT_SCALE)) / .875f;
        // 原蛋糕上表面为 Y=.5，旋转后朝脸内 +Z；底面朝脸外 -Z，固定从同一侧缺口。
        return new Matrix4f().translate(face.x() / 16f, face.y() / 16f + height * FACE_CAKE_VERTICAL_OFFSET, face.z() / 16f - FACE_CAKE_FORWARD_OFFSET)
                .rotateX((float) Math.PI / 2).scale(x, Math.min(x, z) * FACE_CAKE_DEPTH_SCALE, z).translate(-.5f, -.5f, -.5f);
    }

    private static void warn(Snapshot s) {
        if (!s.warned && FaceCakeClient.debug()) {
            s.warned = true;
            org.apache.logging.log4j.LogManager.getLogger().debug("蛋糕脸部锚点暂不可用：{} / {} / {}", s.maid.getUUID(), s.backend, s.face == null ? "无可靠脸部几何" : s.face.id());
        }
    }

    private static void debug(Snapshot s, Matrix4f head, MultiBufferSource buffers) {
        var v = buffers.getBuffer(RenderType.lines());
        WORK.last().pose().set(head).mul(s.local);
        WORK.last().normal().set(WORK.last().pose()).invert().transpose();
        LevelRenderer.renderLineBox(WORK, v, .0625, 0, .0625, .9375, .5, .9375, .2f, 1f, 1f, 1f);
        WORK.last().pose().set(head);
        WORK.last().normal().set(head).invert().transpose();
        float x = s.face.x() / 16f, y = s.face.y() / 16f, z = s.face.z() / 16f;
        LevelRenderer.renderLineBox(WORK, v, x - .008, y - .008, z - .008, x + .008, y + .008, z + .008, 1f, .2f, .2f, 1f);
        float cy = y + FACE_CAKE_VERTICAL_OFFSET * s.face.height() / 16f, cz = z - FACE_CAKE_FORWARD_OFFSET;
        LevelRenderer.renderLineBox(WORK, v, x - .006, cy - .006, cz - .006, x + .006, cy + .006, cz + .006, .2f, 1f, .2f, 1f);
        LevelRenderer.renderLineBox(WORK, v, x - .002, cy - .002, cz - .12, x + .002, cy + .002, cz, .3f, .5f, 1f, 1f);
    }

    @SubscribeEvent
    public static void stage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            frame++;
            entityPass = true;
            PROJECTION.set(RenderSystem.getProjectionMatrix());
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES || event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL)
            entityPass = false;
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!FaceCakeClient.debug() || !(mc.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof EntityMaid maid))
            return;
        var s = SNAPSHOTS.get(maid.getUUID());
        if (s == null) return;
        var anchor = Component.translatable("gui.moreanimation.facecake.anchor." + (s.face == null ? "unsupported" : s.face.eyes() ? "eyes" : "head"));
        event.getGuiGraphics().drawString(mc.font, Component.translatable("gui.moreanimation.facecake.debug", s.backend, s.face == null ? s.model : s.face.id(), s.face == null ? "-" : s.face.head(), FaceCakeClient.stage(maid), anchor), 8, 42, 0xFFDD99);
    }

    public static String metrics() {
        return "snapshots=" + SNAPSHOTS.size() + " " + FaceCakeModelCache.metrics();
    }
}
