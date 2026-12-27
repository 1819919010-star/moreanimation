package com.github.JumDa5he.moreanimation.mixin;

import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackPhysics;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import com.github.JumDa5he.moreanimation.sack.SackInteractions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityMaid.class)
public abstract class MaidSackStateMixin implements MaidSackState.Access, SackPhysics.Access {
    @Unique private static final EntityDataAccessor<Byte> moreanimation$SACK =
            SynchedEntityData.defineId(EntityMaid.class, EntityDataSerializers.BYTE);
    @Unique private static final String moreanimation$SACK_KEY = "MoreAnimationSack";
    @Unique private static final String moreanimation$BALANCE_KEY = "MoreAnimationSackBalance";
    @Unique private static final EntityDataAccessor<CompoundTag> moreanimation$BALANCE =
            SynchedEntityData.defineId(EntityMaid.class, EntityDataSerializers.COMPOUND_TAG);
    @Unique private SackPhysics.Snapshot moreanimation$balance;
    @Unique private long moreanimation$impactSequence;

    @Override
    public SackPhysics.Snapshot moreanimation$balance() { return moreanimation$balance; }

    @Override
    public boolean moreanimation$acceptImpulse(long sequence) {
        if (sequence <= moreanimation$impactSequence) return false;
        moreanimation$impactSequence = sequence;
        return true;
    }

    @Override
    public void moreanimation$setBalance(CompoundTag tag) {
        ((EntityMaid)(Object)this).getEntityData().set(moreanimation$BALANCE, tag);
    }

    @Inject(method = "onSyncedDataUpdated", at = @At("TAIL"))
    private void moreanimation$readBalance(EntityDataAccessor<?> changed, CallbackInfo ci) {
        if (!moreanimation$BALANCE.equals(changed)) return;
        EntityMaid maid = (EntityMaid)(Object)this;
        boolean low = SackPhysics.of(maid).groundedPose();
        moreanimation$balance = SackPhysics.decode(maid.getEntityData().get(moreanimation$BALANCE));
        if (low != moreanimation$balance.groundedPose()) maid.refreshDimensions();
    }

    @Inject(method = "defineSynchedData", at = @At("TAIL"))
    private void moreanimation$defineSack(SynchedEntityData.Builder builder, CallbackInfo ci) {
        builder.define(moreanimation$SACK, (byte) 0);
        builder.define(moreanimation$BALANCE, new CompoundTag());
    }

    @Inject(method = "getDefaultDimensions", at = @At("RETURN"), cancellable = true)
    private void moreanimation$groundedDimensions(net.minecraft.world.entity.Pose pose,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.entity.EntityDimensions> result) {
        var balance = moreanimation$balance;
        if (balance == null || !balance.groundedPose()) return;
        float height = Math.min(balance.height(), balance.width() * 1.38f);
        result.setReturnValue(net.minecraft.world.entity.EntityDimensions.fixed(balance.width(), height).withEyeHeight(height * .82f));
    }

    @Override
    public byte moreanimation$getSackState() {
        return ((EntityMaid) (Object) this).getEntityData().get(moreanimation$SACK);
    }

    @Override
    public void moreanimation$setSackState(byte state) {
        EntityMaid maid = (EntityMaid)(Object)this;
        maid.getEntityData().set(moreanimation$SACK, state);
        if (!maid.level().isClientSide() && state == 0 && SackPhysics.of(maid) != SackPhysics.IDLE)
            moreanimation$setBalance(new CompoundTag());
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void moreanimation$saveSack(CompoundTag data, CallbackInfo ci) {
        // 本体死亡时可能另外保存魂符，复活时不能把已经掉落的麻袋再带回来。
        if (moreanimation$getSackState() != 0 && !((EntityMaid) (Object) this).isDeadOrDying()) {
            data.putByte(moreanimation$SACK_KEY, moreanimation$getSackState());
            SackPhysics.Snapshot balance = SackPhysics.of((EntityMaid)(Object)this);
            if (balance.phase() == SackPhysics.Phase.FALLING || balance.groundedPose()) {
                CompoundTag saved = balance.encode();
                // 事件序号仅对当前运行的服务器有意义。
                saved.remove("Event");
                data.put(moreanimation$BALANCE_KEY, saved);
            }
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void moreanimation$loadSack(CompoundTag data, CallbackInfo ci) {
        moreanimation$setSackState((byte) MaidSackState.fromId(data.getByte(moreanimation$SACK_KEY)).ordinal());
        moreanimation$setBalance(moreanimation$getSackState() == 0 ? new CompoundTag() : data.getCompound(moreanimation$BALANCE_KEY));
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void moreanimation$beforeCommandKill(Entity.RemovalReason reason, CallbackInfo ci) {
        // 本体会在 KILLED 移除中生成墓碑胶片，先结算实体上的空袋。
        if (reason == Entity.RemovalReason.KILLED) SackInteractions.confirmedDeath((EntityMaid) (Object) this);
    }
}
