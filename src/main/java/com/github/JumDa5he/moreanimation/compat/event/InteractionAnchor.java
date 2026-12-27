package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.collision.BlockSupport;
import com.github.JumDa5he.moreanimation.collision.CollisionContacts;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * 面部和尾巴交互共用身份校验、固定姿势及恢复路径。
 */
interface InteractionAnchor {
    UUID token();

    default MaidRef ref() {
        return new MaidRef(maidEntityId(), maidId(), dimension().location());
    }

    UUID playerId();

    UUID maidId();

    int maidEntityId();

    ResourceKey<Level> dimension();

    Vec3 playerAnchor();

    float playerYaw();

    float cameraPitch();

    Vec3 maidAnchor();

    float maidYaw();

    static Vec3 prepare(ServerPlayer player, EntityMaid maid, double distance, double maxDistanceSqr,
                        InteractionAnimationGuard.Kind kind, UUID token) {
        if (!player.isAlive() || player.isSpectator() || player.isPassenger() || player.isSleeping()
                || player.level() != maid.level() || player.distanceToSqr(maid) > maxDistanceSqr
                || !player.getUUID().equals(maid.getOwnerUUID()) || maid.isPassenger() || maid.isVehicle()
                || !InteractionAnimationGuard.canAcquire(maid) || InteractionAnimationGuard.playerBusy(player.getUUID())
                || MaidInteractionEvent.isMovementControlled(maid)) return null;
        var position = player.position().add(Vec3.directionFromRotation(0, player.getYRot()).scale(distance));
        var level = player.serverLevel();
        var bounds = maid.getBoundingBox().move(position.subtract(maid.position())).deflate(.001);
        // 平地发起的互动允许一格台阶，不能把女仆固定到悬崖外。飞行与水中操作沿用原规则。
        boolean grounded = player.onGround() && !player.getAbilities().flying && !player.isInWater() && !maid.isNoGravity();
        if (!level.getWorldBorder().isWithinBounds(bounds) || !level.noCollision(maid, bounds)
                || (grounded && !BlockSupport.below(maid, bounds, 1.002))
                || !player.hasLineOfSight(maid)
                || level.clip(new ClipContext(player.getEyePosition(), bounds.getCenter(), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) {
            player.displayClientMessage(Component.translatable("message.moreanimation.interaction_space"), true);
            return null;
        }
        return InteractionAnimationGuard.acquire(maid, kind, token, player.getUUID()) ? position : null;
    }

    default void place(ServerPlayer player, EntityMaid maid) {
        InteractionRecovery.save(maid, token());
        hold(player, maid);
        CollisionContacts.rebaseAfterPlacement(maid);
    }

    default EntityMaid resolveMaid(ServerPlayer player) {
        var level = player.server.getLevel(dimension());
        return level != null && level.getEntity(maidId()) instanceof EntityMaid maid
                && maid.getId() == maidEntityId() ? maid : null;
    }

    default boolean valid(ServerPlayer player, EntityMaid maid, double maxDistanceSqr) {
        return player.isAlive() && !player.isSpectator() && !player.isPassenger() && !player.isSleeping()
                && !maid.isPassenger() && !maid.isVehicle() && playerId().equals(player.getUUID())
                && maidId().equals(maid.getUUID()) && maid.getId() == maidEntityId()
                && token().equals(InteractionAnimationGuard.session(maid)) && InteractionAnimationGuard.canAcquire(maid)
                && player.level().dimension().equals(dimension()) && player.level() == maid.level()
                && player.distanceToSqr(maid) <= maxDistanceSqr && playerId().equals(maid.getOwnerUUID());
    }

    default void hold(ServerPlayer player, EntityMaid maid) {
        Vec3 pos = playerAnchor();
        player.setPos(pos.x, pos.y, pos.z);
        player.setDeltaMovement(Vec3.ZERO);
        player.setYRot(playerYaw());
        player.setXRot(cameraPitch());
        player.setYHeadRot(playerYaw());
        player.hurtMarked = true;

        Vec3 anchor = maidAnchor();
        maid.getNavigation().stop();
        maid.setNoAi(true);
        maid.setPos(anchor.x, anchor.y, anchor.z);
        maid.setDeltaMovement(Vec3.ZERO);
        maid.setYRot(maidYaw());
        maid.setXRot(0);
        maid.setYHeadRot(maidYaw());
        maid.setYBodyRot(maidYaw());
        maid.hurtMarked = true;
    }

    default boolean release(EntityMaid maid) {
        if (maid != null) InteractionRecovery.restore(maid, token());
        return InteractionAnimationGuard.release(maidId(), token());
    }
}
