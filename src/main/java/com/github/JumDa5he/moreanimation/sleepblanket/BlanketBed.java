package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.tartaricacid.touhoulittlemaid.block.BlockMaidBed;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitBlocks;
import com.github.tartaricacid.touhoulittlemaid.tileentity.TileEntityMaidBed;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** 仅识别当前本体睡眠任务实际使用的双格女仆床，以床头规范化。 */
public record BlanketBed(BlockPos head, Direction facing) {
    public static BlanketBed resolve(Level level, BlockPos clicked) {
        if (!level.hasChunkAt(clicked)) return null;
        var state = level.getBlockState(clicked);
        if (!state.is(InitBlocks.MAID_BED.get())) return null;
        Direction facing = state.getValue(BlockMaidBed.FACING);
        BlockPos head = state.getValue(BlockMaidBed.PART) == BedPart.HEAD ? clicked : clicked.relative(facing);
        BlockPos foot = head.relative(facing.getOpposite());
        if (!level.hasChunkAt(head) || !level.hasChunkAt(foot)) return null;
        var hs = level.getBlockState(head);
        var fs = level.getBlockState(foot);
        if (!hs.is(InitBlocks.MAID_BED.get()) || !fs.is(InitBlocks.MAID_BED.get())
                || hs.getValue(BlockMaidBed.PART) != BedPart.HEAD || fs.getValue(BlockMaidBed.PART) != BedPart.FOOT
                || hs.getValue(BlockMaidBed.FACING) != facing || fs.getValue(BlockMaidBed.FACING) != facing
                || !(level.getBlockEntity(head) instanceof TileEntityMaidBed)) return null;
        return new BlanketBed(head.immutable(), facing);
    }

    public boolean contains(EntityMaid maid) {
        return maid.isAlive() && !maid.isRemoved() && maid.isSleeping()
                && maid.getSleepingPos().map(p -> equals(resolve(maid.level(), p))).orElse(false)
                && searchBox().contains(maid.position());
    }

    public AABB searchBox() {
        return new AABB(head).minmax(new AABB(head.relative(facing.getOpposite()))).inflate(1.0);
    }

    /** 床局部原点在床头外沿中点，正纵轴指向床尾。 */
    public Vec3 local(Vec3 point) {
        double dx = point.x - head.getX() - .5, dz = point.z - head.getZ() - .5;
        return new Vec3(-facing.getStepZ() * dx + facing.getStepX() * dz, point.y - head.getY(),
                -facing.getStepX() * dx - facing.getStepZ() * dz + .5);
    }

    public Vec3 world(Vec3 p) {
        return new Vec3(head.getX() + .5 - facing.getStepZ() * p.x - facing.getStepX() * (p.z - .5),
                head.getY() + p.y, head.getZ() + .5 + facing.getStepX() * p.x - facing.getStepZ() * (p.z - .5));
    }

    public Vec3 center() {
        return Vec3.atCenterOf(head).add(-facing.getStepX() * 0.5, 0, -facing.getStepZ() * 0.5);
    }
}
