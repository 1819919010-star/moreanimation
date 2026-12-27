package com.github.JumDa5he.moreanimation.client.render;

import com.github.JumDa5he.moreanimation.client.InteractionBoneSnapshot;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmRenderPass;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.util.ArrayList;

/**
 * 按世界和实体绘制层级复用矩阵。内层预览不继承外层许可，返回后继续使用原来的相机。
 */
@Mod.EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class EffectRenderContext {
    private static final class Pass {
        final PoseStack.Pose view = new PoseStack().last();
        final Matrix4f inverse = new Matrix4f();
        long frame, viewFrame = -1;
        int depth;
        boolean mainCall;
        EntityMaid current;
        Vec3 camera = Vec3.ZERO;

        void reset() {
            current = null;
            mainCall = false;
            depth = 0;
        }
    }

    private static final ArrayList<Pass> PASSES = new ArrayList<>();
    private static Pass pass = new Pass();
    private static int levelDepth;
    private static long sequence;

    private EffectRenderContext() {
    }

    @SubscribeEvent
    public static void endFrame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        InteractionBoneSnapshot.clear();
        YsmRenderPass.endFrame();
        if (levelDepth == 0) return;
        // 其他渲染扩展中途抛错或取消时清理没能走到返回点的层。
        for (int i = 0; i < levelDepth; i++) PASSES.get(i).reset();
        levelDepth = 0;
        pass = PASSES.get(0);
    }

    public static void beginFrame() {
        if (levelDepth == PASSES.size()) PASSES.add(new Pass());
        pass = PASSES.get(levelDepth++);
        pass.reset();
        pass.frame = ++sequence;
    }

    public static void endLevel() {
        if (levelDepth == 0) return;
        pass.reset();
        if (--levelDepth > 0) pass = PASSES.get(levelDepth - 1);
    }

    public static void enterMainCall() {
        pass.mainCall = true;
    }

    public static void enterEntity(Entity entity, double x, double y, double z, PoseStack stack) {
        boolean world = pass.mainCall;
        pass.mainCall = false;
        if (++pass.depth != 1 || !world || !(entity instanceof EntityMaid maid)) return;
        var pose = stack.last();
        Vec3 camera = pass.camera;
        if (pass.viewFrame != pass.frame || !pass.view.pose().equals(pose.pose())
                || camera.x != x || camera.y != y || camera.z != z) {
            pass.view.pose().set(pose.pose());
            pass.view.normal().set(pose.normal());
            pass.view.pose().invert(pass.inverse);
            pass.camera = new Vec3(x, y, z);
            pass.viewFrame = pass.frame;
        }
        if (pass.inverse.isFinite()) pass.current = maid;
    }

    public static void endEntity() {
        if (pass.depth > 0 && --pass.depth == 0) pass.current = null;
    }

    public static boolean accepts(EntityMaid maid, MultiBufferSource buffers) {
        return maid != null && pass.depth == 1 && pass.current == maid && buffers != null;
    }

    public static long frame() {
        return pass.frame;
    }

    public static PoseStack.Pose viewPose() {
        return pass.view;
    }

    public static Vec3 camera() {
        return pass.camera;
    }

    public static boolean modelRelativeToWorld(Matrix4fc model, Vec3 origin, Matrix4f output) {
        if (pass.depth != 1 || pass.current == null) return false;
        pass.inverse.mul(model, output);
        Vec3 camera = pass.camera;
        output.m30((float) (camera.x - origin.x + output.m30()));
        output.m31((float) (camera.y - origin.y + output.m31()));
        output.m32((float) (camera.z - origin.z + output.m32()));
        return output.isFinite() && Math.abs(output.determinant3x3()) > 1.e-7f;
    }

    public static Vec3 world(Vector3f rendered) {
        Vector3f relative = pass.inverse.transformPosition(rendered, new Vector3f());
        return pass.camera.add(relative.x, relative.y, relative.z);
    }

    public static Vector3f rendered(Vec3 world) {
        Vec3 camera = pass.camera;
        return pass.view.pose().transformPosition(new Vector3f((float) (world.x - camera.x),
                (float) (world.y - camera.y), (float) (world.z - camera.z)));
    }
}
