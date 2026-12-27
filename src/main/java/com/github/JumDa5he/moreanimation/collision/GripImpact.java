package com.github.JumDa5he.moreanimation.collision;

import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig.*;

/** 只在女仆原有的移动前后取样。抓点、准星及展示模型的速度均不能直接造成伤害。 */
final class GripImpact {
    private record Recovery(EntityMaid maid, DamageSource source, int hurtUntil, long cooldown,
                            MaidAnimationData.ExpressionFrame face) {}
    private static final Map<UUID, Recovery> RECOVERY = new HashMap<>();

    private Vec3 requested;
    private Vec3 priorMovement = Vec3.ZERO;
    private float health, fall;
    private boolean slam, swing, thrown;
    private int wallFaces;

    void before(EntityMaid maid, Vec3 velocity, boolean down, boolean sideways, boolean launched) {
        requested = velocity;
        health = maid.getHealth();
        fall = maid.fallDistance;
        slam = down;
        swing = sideways;
        thrown = launched;
    }

    /** 返回本次甩出是否已碰到实体表面。一次贴墙只结算首次撞击，落地不再重复结算。 */
    boolean after(EntityMaid maid, Vec3 moved) {
        Vec3 v = requested;
        requested = null;
        if (v == null || !(maid.level() instanceof ServerLevel level)) return false;
        // 近墙最后一小段往往恰好在减速。只保留前一刻同向、已经实际走过的法向位移。
        Vec3 previous = priorMovement;
        priorMovement = moved;
        boolean floor = v.y < 0 && maid.verticalCollisionBelow && moved.y > v.y + 1.e-6;
        // 按四个墙面方向分别去重，沿一面墙滑到拐角时仍能撞上另一面。
        boolean touching = maid.horizontalCollision;
        int faces = 0;
        if (touching && Math.abs(moved.x - v.x) > 1.e-6) faces |= v.x > 0 ? 1 : 2;
        if (touching && Math.abs(moved.z - v.z) > 1.e-6) faces |= v.z > 0 ? 4 : 8;
        int fresh = faces & ~wallFaces;
        wallFaces = faces;
        if (!(floor || touching) || !maid.isAlive() || maid.isRemoved() || maid.noPhysics || maid.isPassenger()
                || maid.isInWaterOrBubble() || maid.isInLava() || !GRIP_DAMAGE.get()) return floor;
        double x = 0, z = 0;
        if (fresh != 0 && (swing || thrown)) {
            if ((fresh & 3) != 0) x = GripImpactMotion.normalSpeed(previous.x, v.x);
            if ((fresh & 12) != 0) z = GripImpactMotion.normalSpeed(previous.z, v.z);
        }
        double wall = Math.hypot(x, z);
        double down = floor ? -v.y : 0;
        boolean hitWall = wall > 0 && wall > down;
        double severity = GripImpactMotion.strength(wall, down, v.horizontalDistance(), slam, thrown);
        boolean natural = floor && maid.getHealth() < health && maid.getLastDamageSource() != null
                && maid.getLastDamageSource().is(DamageTypes.FALL);
        if (!natural && severity <= 0) return floor;
        long now = level.getGameTime();
        var recovery = RECOVERY.get(maid.getUUID());
        if (recovery != null && recovery.cooldown > now) return true;

        Direction side = !hitWall ? Direction.DOWN : x >= z
                ? (v.x > 0 ? Direction.EAST : Direction.WEST) : (v.z > 0 ? Direction.SOUTH : Direction.NORTH);
        var contact = surface(maid, level, side);
        if (contact == null) return floor;
        var state = contact.state();
        DamageSource source = natural ? maid.getLastDamageSource()
                : hitWall ? maid.damageSources().flyIntoWall() : maid.damageSources().fall();
        if (!natural) {
            // 原版摔落已交给方块和护具处理，不能再叠加或绕过已取消的长距离摔落。
            if (floor && fall > 3 || maid.getHealth() < health || maid.hurtTime > 0) return true;
            if (state.is(Blocks.SLIME_BLOCK) || state.is(Blocks.POWDER_SNOW)) return true;
            double cushion = state.getBlock() instanceof BedBlock || state.is(Blocks.HAY_BLOCK)
                    || state.is(Blocks.HONEY_BLOCK) ? .25 : 1;
            float damage = (float) Math.min(Math.min(MAX_GRIP_DAMAGE.get(), health - 1.), severity * cushion);
            if (damage <= 0 || !maid.hurt(source, damage) || maid.getHealth() >= health) return true;
        }
        if (!maid.isAlive() || maid.isRemoved()) return true;

        // 使用已有临时面部通道，结束后重新读取手选表情或仍在进行的拎持反应。
        // 红闪期间立即开始，红闪结束后再留两个完整的一秒表情循环。
        int duration = 40 + Math.max(0, Math.min(10, maid.hurtTime));
        var face = LIFT_REACTIONS.get() ? new MaidAnimationData.ExpressionFrame(
                "dizziness", MaidAnimationData.LIFT_EXPRESSION, now, duration) : null;
        RECOVERY.put(maid.getUUID(), new Recovery(maid, source, maid.tickCount + maid.hurtTime, now + 14, face));
        if (face != null) MaidAnimationData.syncExpression(maid);
        var box = maid.getBoundingBox();
        var point = box.getCenter().add(side.getStepX() * box.getXsize() * .48,
                side.getStepY() * box.getYsize() * .47, side.getStepZ() * box.getZsize() * .48);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state).setPos(contact.pos()), point.x, point.y, point.z,
                5 + (int)(severity * 2), .13, hitWall ? .18 : .035, .13, .065);
        if (!natural) level.playSound(null, point.x, point.y, point.z, state.getSoundType(level, contact.pos(), maid).getFallSound(),
                maid.getSoundSource(), .62f, .87f + maid.getRandom().nextFloat() * .14f);
        return true;
    }

    private record Surface(BlockState state, BlockPos pos) {
    }

    /** 复查受阻方向上的薄片。碰到生物、被牵引限速或旁边有装饰方块均不算撞墙。 */
    private static Surface surface(EntityMaid maid, ServerLevel level, Direction side) {
        AABB box = maid.getBoundingBox().deflate(.002).move(side.getStepX() * .018,
                side.getStepY() * .018, side.getStepZ() * .018);
        var context = CollisionContext.of(maid);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY - .5, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (!level.isLoaded(pos)) continue;
            var state = level.getBlockState(pos);
            if (state.isAir()) continue;
            var shape = state.getCollisionShape(level, pos, context);
            if (shape.isEmpty()) continue;
            var local = box.move(-pos.getX(), -pos.getY(), -pos.getZ());
            for (var piece : shape.toAabbs()) {
                if (local.intersects(piece)) return new Surface(state, pos.immutable());
            }
        }
        return null;
    }

    /** 仅放行本次环境撞击自身的红闪。战斗、其他伤害和重伤动作仍能打断牵引。 */
    static boolean ownHurt(EntityMaid maid) {
        var r = RECOVERY.get(maid.getUUID());
        return r != null && r.maid == maid && maid.tickCount <= r.hurtUntil
                && maid.getLastDamageSource() == r.source;
    }

    static MaidAnimationData.ExpressionFrame face(EntityMaid maid) {
        var r = RECOVERY.get(maid.getUUID());
        return r != null && r.maid == maid && r.face != null && LIFT_REACTIONS.get()
                && maid.level().getGameTime() < r.face.start() + r.face.duration() ? r.face : null;
    }

    static void tick(MinecraftServer server) {
        if (RECOVERY.isEmpty()) return;
        var iterator = RECOVERY.values().iterator();
        while (iterator.hasNext()) {
            var r = iterator.next();
            var maid = r.maid;
            if (maid.isRemoved() || !maid.isAlive() || maid.getServer() != server) {
                iterator.remove();
                continue;
            }
            if (maid.level().getGameTime() < r.cooldown || !maid.isSleeping() && face(maid) != null) continue;
            iterator.remove();
            if (r.face != null) MaidAnimationData.syncExpression(maid);
        }
    }

    static void forget(EntityMaid maid) { RECOVERY.remove(maid.getUUID()); }
    static void clear() { RECOVERY.clear(); }
}
