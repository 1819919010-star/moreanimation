package com.github.JumDa5he.moreanimation.compat.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.UUID;

/**
 * 数字编号仅用于快速定位，跨加载和换维度后必须再核实唯一身份。
 */
public record MaidRef(int id, UUID uuid, ResourceLocation dimension) {
    public MaidRef(EntityMaid maid) {
        this(maid.getId(), maid.getUUID(), maid.level().dimension().location());
    }

    public MaidRef(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readUUID(), buf.readResourceLocation());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeUUID(uuid);
        buf.writeResourceLocation(dimension);
    }

    public boolean in(Level level) {
        return level != null && dimension.equals(level.dimension().location());
    }

    public boolean matches(EntityMaid maid) {
        return maid != null && id == maid.getId() && uuid.equals(maid.getUUID()) && in(maid.level());
    }

    public EntityMaid resolve(Level level) {
        return in(level) && level.getEntity(id) instanceof EntityMaid maid && !maid.isRemoved()
                && uuid.equals(maid.getUUID()) ? maid : null;
    }
}
