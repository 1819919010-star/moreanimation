package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 让原版阴影和第一人称抓点使用同一插值，台阶边缘也按显示位置采样。只调整阴影方法的局部量。 */
@Mixin(EntityRenderDispatcher.class)
abstract class MaidGripShadowMixin {
    @ModifyVariable(method = "renderShadow", at = @At("STORE"), ordinal = 0, require = 0)
    private static double moreanimation$shadowX(double x, PoseStack stack, MultiBufferSource buffers,
                                               Entity entity, float strength, float partial, LevelReader level, float radius) {
        return entity instanceof EntityMaid maid ? x + BoneHitPicker.shadowOffset(maid).x : x;
    }

    @ModifyVariable(method = "renderShadow", at = @At("STORE"), ordinal = 2, require = 0)
    private static double moreanimation$shadowZ(double z, PoseStack stack, MultiBufferSource buffers,
                                               Entity entity, float strength, float partial, LevelReader level, float radius) {
        return entity instanceof EntityMaid maid ? z + BoneHitPicker.shadowOffset(maid).z : z;
    }

    @ModifyVariable(method = "renderShadow", at = @At("STORE"), ordinal = 0, require = 0)
    private static PoseStack.Pose moreanimation$shadowPose(PoseStack.Pose pose, PoseStack stack, MultiBufferSource buffers,
                                                          Entity entity, float strength, float partial, LevelReader level, float radius) {
        if (!(entity instanceof EntityMaid maid)) return pose;
        var d = BoneHitPicker.shadowOffset(maid);
        if (d.lengthSqr() < 1.e-8) return pose;
        // 原始矩阵仍会给命中箱、后续实体和其他渲染层使用，不在原矩阵上平移。
        var shifted = new PoseStack().last();
        shifted.pose().set(pose.pose()).translate((float)d.x, 0, (float)d.z);
        shifted.normal().set(pose.normal());
        return shifted;
    }
}
