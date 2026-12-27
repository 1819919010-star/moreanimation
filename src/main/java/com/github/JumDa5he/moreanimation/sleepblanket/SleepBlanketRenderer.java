package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Vector3f;

import static com.github.JumDa5he.moreanimation.sleepblanket.BlanketShape.SURFACE_OFFSET;

@EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT)
public final class SleepBlanketRenderer extends EntityRenderer<SleepBlanketEntity> {
    private static final ResourceLocation[] WOOL = new ResourceLocation[16];
    private static final RenderType WOOL_LAYER = RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS);

    static {
        for (var color : DyeColor.values())
            WOOL[color.getId()] = ModResources.vanilla("block/" + color.getName() + "_wool");
    }

    public SleepBlanketRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0;
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(SleepBlankets.TYPE.get(), SleepBlanketRenderer::new);
    }

    @Override
    public ResourceLocation getTextureLocation(SleepBlanketEntity entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }

    @Override
    public void render(SleepBlanketEntity entity, float yaw, float partial, PoseStack poses, MultiBufferSource buffers, int light) {
        if (!entity.blanketVisible() || !BlanketRenderConfig.RENDER.get()) return;
        if (entity.position().distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()) > 64 * 64)
            return;
        var mesh = BlanketSupport.mesh(entity, partial);
        if (mesh == null) return;
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        TextureAtlasSprite sprite = atlas.apply(WOOL[entity.color().getId()]);
        if (sprite.contents().name().getPath().equals("missingno")) sprite = atlas.apply(WOOL[0]);
        poses.pushPose();
        try {
            drawBlanket(entity, poses, buffers, light, mesh, sprite);
        } finally {
            poses.popPose();
        }
        if (debug())
            renderNameTag(entity, Component.literal(entity.bed().head().toShortString() + " / " + entity.bed().facing() + " / " + entity.maidId().map(Object::toString).orElse("?") + " / " + BlanketSupport.status(entity)), poses, buffers, light, partial);
    }

    private void drawBlanket(SleepBlanketEntity entity, PoseStack poses, MultiBufferSource buffers, int light,
                             BlanketSurface.Mesh mesh, TextureAtlasSprite sprite) {
        // 局部正纵向朝床脚，先绕床头中心旋转，再退到床头外沿。
        poses.mulPose(Axis.YP.rotationDegrees(180 - entity.bed().facing().toYRot()));
        poses.translate(0, SURFACE_OFFSET, -0.5);
        var v = buffers.getBuffer(WOOL_LAYER);
        drawContour(poses, v, sprite, light, BlanketSupport.drawMesh(entity));
        if (debug()) drawDebug(poses, buffers, entity, mesh);
    }

    private boolean debug() {
        return BlanketRenderConfig.DEBUG.get() || entityRenderDispatcher.shouldRenderHitBoxes();
    }

    private static void drawContour(PoseStack poses, VertexConsumer out, TextureAtlasSprite sprite, int light, BlanketDrawMesh mesh) {
        if (mesh == null) return;
        long started = System.nanoTime();
        var data = mesh.vertices();
        var pose = poses.last();
        var p = pose.pose();
        var n = pose.normal();
        float p00 = p.m00(), p01 = p.m01(), p02 = p.m02(), p10 = p.m10(), p11 = p.m11(), p12 = p.m12();
        float p20 = p.m20(), p21 = p.m21(), p22 = p.m22(), p30 = p.m30(), p31 = p.m31(), p32 = p.m32();
        float n00 = n.m00(), n01 = n.m01(), n02 = n.m02(), n10 = n.m10(), n11 = n.m11(), n12 = n.m12();
        float n20 = n.m20(), n21 = n.m21(), n22 = n.m22();
        // 原接口每次创建向量；直接使用相同的列主序乘法，位置含平移，法线不含平移。
        for (int k = 0; k < data.length; k += 8) {
            float x = data[k], y = data[k + 1], z = data[k + 2], nx = data[k + 3], ny = data[k + 4], nz = data[k + 5];
            out.addVertex(p00 * x + p10 * y + p20 * z + p30, p01 * x + p11 * y + p21 * z + p31, p02 * x + p12 * y + p22 * z + p32)
                    .setColor(255, 255, 255, 255).setUv(sprite.getU(data[k + 6] / 16F), sprite.getV(data[k + 7] / 16F))
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(n00 * nx + n10 * ny + n20 * nz, n01 * nx + n11 * ny + n21 * nz, n02 * nx + n12 * ny + n22 * nz);
        }
        BlanketSupport.drew(System.nanoTime() - started);
    }

    private static Vector3f vec(Vec3 p) {
        return new Vector3f((float) p.x, (float) p.y, (float) p.z);
    }

    private static void drawDebug(PoseStack p, MultiBufferSource buffers, SleepBlanketEntity entity, BlanketSurface.Mesh mesh) {
        var out = buffers.getBuffer(RenderType.lines());
        line(p, out, new Vec3(0, .58, 0), new Vec3(.5, .58, 0), 1, 0, 0);
        line(p, out, new Vec3(0, .58, 0), new Vec3(0, 1.08, 0), 0, 1, 0);
        line(p, out, new Vec3(0, .58, 0), new Vec3(0, .58, .5), 0, 0, 1);
        var frame = BlanketSupport.frame(entity);
        if (frame != null) for (var part : frame.parts())
            for (int i = 0; i < 8; i++)
                for (int axis = 1; axis <= 4; axis *= 2)
                    if ((i & axis) == 0) {
                        boolean head = part.role() == BlanketSupport.Role.HEAD, tail = part.role() == BlanketSupport.Role.TAIL;
                        line(p, out, part.corners().get(i), part.corners().get(i | axis), head ? 1 : 0, tail ? 1 : .5F, head ? 0 : 1);
                    }
        for (int z = 0; z < mesh.rows(); z++)
            for (int x = 0; x < mesh.columns(); x++)
                if (mesh.cell(x, z)) {
                    int a = mesh.index(x, z), b = mesh.index(x, z + 1), c = mesh.index(x + 1, z + 1), d = mesh.index(x + 1, z);
                    if (!mesh.cell(x - 1, z)) line(p, out, mesh.points()[a], mesh.points()[b], 0, 1, 1);
                    if (!mesh.cell(x + 1, z)) line(p, out, mesh.points()[c], mesh.points()[d], 0, 1, 1);
                    if (!mesh.cell(x, z - 1)) line(p, out, mesh.points()[a], mesh.points()[d], 1, 1, 0);
                    if (!mesh.cell(x, z + 1)) line(p, out, mesh.points()[b], mesh.points()[c], 0, 1, 1);
                }
    }

    private static void line(PoseStack p, VertexConsumer out, Vec3 a, Vec3 b, float r, float g, float blue) {
        var n = vec(b.subtract(a).normalize());
        for (var point : new Vec3[]{a, b})
            out.addVertex(p.last().pose(), (float) point.x, (float) point.y, (float) point.z)
                    .setColor(r, g, blue, 1).setNormal(p.last(), n.x, n.y, n.z);
    }
}
