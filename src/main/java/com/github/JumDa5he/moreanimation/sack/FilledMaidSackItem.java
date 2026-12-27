package com.github.JumDa5he.moreanimation.sack;

import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.tartaricacid.touhoulittlemaid.api.event.MaidAndItemTransformEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.item.AbstractStoreMaidItem;
import com.github.tartaricacid.touhoulittlemaid.item.ItemSmartSlab;
import com.github.tartaricacid.touhoulittlemaid.util.PlaceHelper;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class FilledMaidSackItem extends AbstractStoreMaidItem {
    private static final String VERSION = "SackDataVersion";
    private static final String TICKET = "SackTicket";
    private static final String SNAPSHOT_HASH = "SackSnapshotHash";
    private static final Set<UUID> RESTORING = new HashSet<>();

    public FilledMaidSackItem() {
        super(new Properties().stacksTo(1));
    }

    static ItemStack store(EntityMaid maid, UUID ticket) {
        ItemStack stack = new ItemStack(ModItems.FILLED_MAID_SACK.get());
        ItemSmartSlab.storeMaidData(stack, maid);
        CompoundTag snapshot = getMaidData(stack);
        snapshot.putString("id", Objects.requireNonNull(ForgeRegistries.ENTITY_TYPES.getKey(maid.getType())).toString());
        if (!validSnapshot(snapshot) || !maid.getUUID().equals(snapshot.getUUID("UUID"))) {
            throw new IllegalStateException("女仆存储数据不完整");
        }
        stack.getOrCreateTag().putInt(VERSION, 2);
        stack.getOrCreateTag().putUUID(TICKET, ticket);
        stack.getOrCreateTag().putInt(SNAPSHOT_HASH, snapshot.hashCode());
        return stack;
    }

    private static boolean validSnapshot(CompoundTag data) {
        return data.hasUUID("UUID") && data.contains("id", Tag.TAG_STRING)
                && data.contains("Health", Tag.TAG_ANY_NUMERIC) && Float.isFinite(data.getFloat("Health"))
                && data.getFloat("Health") > 0 && data.getList("Pos", Tag.TAG_DOUBLE).size() == 3
                && data.contains(EntityMaid.MODEL_ID_TAG, Tag.TAG_STRING)
                && data.contains(EntityMaid.MAID_INVENTORY_TAG, Tag.TAG_COMPOUND)
                && !data.contains("Leash") && !data.contains("Passengers")
                && (!data.contains("Owner") || data.hasUUID("Owner"));
    }

    private static boolean intact(ItemStack stack, CompoundTag data) {
        CompoundTag root = stack.getTag();
        return stack.getCount() == 1 && root != null && (root.getInt(VERSION) == 1 || root.getInt(VERSION) == 2) && root.hasUUID(TICKET)
                && validSnapshot(data) && root.contains(SNAPSHOT_HASH, Tag.TAG_INT)
                && root.getInt(SNAPSHOT_HASH) == data.hashCode();
    }

    private static boolean matchesRecord(SackTransitData transit, UUID id, UUID ticket, ItemStack stack, CompoundTag data) {
        if (!transit.matches(id, ticket)) return false;
        CompoundTag saved = transit.snapshot(id);
        if (saved.isEmpty()) return stack.getTag().getInt(VERSION) == 1;
        ItemStack copy = ItemStack.of(saved);
        return copy.is(ModItems.FILLED_MAID_SACK.get()) && copy.hasTag() && copy.getTag().hasUUID(TICKET)
                && ticket.equals(copy.getTag().getUUID(TICKET)) && data.equals(getMaidData(copy));
    }

    static boolean inTransit(ItemStack stack, ServerLevel level) {
        if (!stack.is(ModItems.FILLED_MAID_SACK.get())) return false;
        CompoundTag data = getMaidData(stack);
        return intact(stack, data) && matchesRecord(SackTransitData.get(level), data.getUUID("UUID"),
                stack.getTag().getUUID(TICKET), stack, data);
    }

    static boolean loaded(ServerLevel level, UUID id) {
        for (ServerLevel dimension : level.getServer().getAllLevels()) {
            if (dimension.getEntity(id) != null) return true;
        }
        return false;
    }

    /**
     * 只补发背包物品。原票据失效后，即使随后找到旧袋也不能再放置。
     */
    static String reissue(ServerPlayer operator, UUID id, UUID ticket) {
        ServerLevel level = operator.serverLevel();
        SackTransitData transit = SackTransitData.get(level);
        if (!transit.matches(id, ticket) || RESTORING.contains(id) || SackInteractions.packing(id)
                || loaded(level, id)) return "blocked";
        ItemStack stack = ItemStack.of(transit.snapshot(id));
        if (!inTransit(stack, level)) return "no_backup";
        CompoundTag data = getMaidData(stack);
        if (!id.equals(data.getUUID("UUID"))) return "blocked";
        var receiver = data.hasUUID("Owner") ? operator.server.getPlayerList().getPlayer(data.getUUID("Owner")) : operator;
        if (receiver == null || !receiver.isAlive() || receiver.isSpectator()) return "offline";
        var inventory = receiver.getInventory();
        int slot = inventory.getFreeSlot();
        if (slot < 0) return "full";
        UUID replacement = UUID.randomUUID();
        stack.getOrCreateTag().putUUID(TICKET, replacement);
        CompoundTag saved = stack.save(new CompoundTag());
        if (!inventory.getItem(slot).isEmpty() || !transit.matches(id, ticket)) return "blocked";
        inventory.setItem(slot, stack);
        if (inventory.getItem(slot) != stack || !transit.replace(id, ticket, replacement, saved)) {
            if (inventory.getItem(slot) == stack) inventory.setItem(slot, ItemStack.EMPTY);
            return "blocked";
        }
        inventory.setChanged();
        LogUtils.getLogger().info("管理员 {} 为 {} 补发了女仆 {} 的麻袋", operator.getUUID(), receiver.getUUID(), id);
        return "success";
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || player.isSpectator() || player instanceof FakePlayer) return InteractionResult.PASS;
        if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        ItemStack stack = context.getItemInHand();
        CompoundTag root = stack.getTag();
        CompoundTag data = getMaidData(stack);
        if (!intact(stack, data)) return fail(player, "invalid");
        if (data.hasUUID("Owner") && !data.getUUID("Owner").equals(player.getUUID())) {
            return fail(player, "not_yours");
        }
        BlockPos pos = context.getClickedPos();
        if (context.getClickedFace() != Direction.UP || PlaceHelper.notSuitableForPlaceMaid(level, pos)
                || !level.mayInteract(player, pos) || !player.mayUseItemAt(pos, Direction.UP, stack)) {
            return fail(player, "no_space");
        }

        UUID id = data.getUUID("UUID");
        UUID ticket = root.getUUID(TICKET);
        SackTransitData transit = SackTransitData.get(level);
        if (SackInteractions.packing(id) || !matchesRecord(transit, id, ticket, stack, data) || !RESTORING.add(id))
            return fail(player, "already_placed");
        EntityMaid candidate = null;
        try {
            if (loaded(level, id)) return fail(player, "already_placed");
            Entity entity = EntityType.by(data).map(type -> type.create(level)).orElse(null);
            if (!(entity instanceof EntityMaid maid)) return fail(player, "invalid");
            candidate = maid;

            // 和照片一样先通知本体扩展再还原快照；失败时物品中的原始数据保持可恢复。
            CompoundTag snapshot = data.copy();
            MinecraftForge.EVENT_BUS.post(new MaidAndItemTransformEvent.ToMaid(maid, stack.copy(), snapshot));
            maid.load(snapshot);
            if (!maid.isAlive() || !maid.getUUID().equals(id) || !SackInteractions.canHandle(maid, player)) {
                return fail(player, "invalid");
            }
            Vec3 at = context.getClickLocation();
            maid.moveTo(at.x, at.y, at.z, maid.getYRot(), maid.getXRot());
            // 手中物品重新落地时结束上一次飞行；后续碰撞、重力和击退照常计算。
            maid.setDeltaMovement(Vec3.ZERO);
            maid.fallDistance = 0;
            AABB bounds = maid.getBoundingBox();
            AABB support = new AABB(bounds.minX, bounds.minY - 0.04, bounds.minZ,
                    bounds.maxX, bounds.minY, bounds.maxZ);
            if (bounds.minY < level.getMinBuildHeight() || bounds.maxY > level.getMaxBuildHeight()
                    || !level.getWorldBorder().isWithinBounds(bounds) || !level.noCollision(maid, bounds)
                    || !level.getBlockCollisions(maid, support).iterator().hasNext()
                    || !level.getEntities(maid, bounds, e -> !e.isSpectator() && e.isAlive()
                    && (e instanceof LivingEntity || e.canBeCollidedWith())).isEmpty()) return fail(player, "no_space");
            MaidSackState.set(maid, MaidSackState.CLOSED_PLACED);
            if (player.getItemInHand(context.getHand()) != stack || !inTransit(stack, level)
                    || !stack.getTag().getUUID(TICKET).equals(ticket)) return fail(player, "invalid");
            if (!level.addFreshEntity(maid)) return fail(player, "no_space");

            transit.finish(id, ticket);
            consume(context, player, stack);
            return InteractionResult.CONSUME;
        } catch (RuntimeException ex) {
            LogUtils.getLogger().warn("恢复麻袋中的女仆失败 {}", id, ex);
            // 附属监听器可能在实体已经入世界后抛错，以实际入场结果完成结算。
            if (candidate != null && level.getEntity(id) == candidate) {
                transit.finish(id, ticket);
                consume(context, player, stack);
                return InteractionResult.CONSUME;
            }
            return fail(player, "invalid");
        } finally {
            RESTORING.remove(id);
        }
    }

    private static void consume(UseOnContext context, Player player, ItemStack stack) {
        // 创造模式会复原原栈数量；仅移除本次用掉的袋子，不覆盖回调期间替换的物品。
        if (player.getItemInHand(context.getHand()) == stack) player.setItemInHand(context.getHand(), ItemStack.EMPTY);
        stack.setCount(0);
    }

    private static InteractionResult fail(Player player, String key) {
        SackInteractions.tip(player, key);
        return InteractionResult.FAIL;
    }

    @Override
    public boolean canFitInsideContainerItems() {
        return false;
    }
}
