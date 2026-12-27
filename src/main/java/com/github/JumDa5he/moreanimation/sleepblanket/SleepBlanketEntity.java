package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.compat.network.BlanketPullPacket;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.network.NetworkHooks;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.UUID;

/**
 * 可存档的床位标记；不控制女仆，不因区块卸载触发返还。
 */
public final class SleepBlanketEntity extends Entity {
    private static final Logger LOG = LogUtils.getLogger();
    private static final EntityDataAccessor<BlockPos> BED = SynchedEntityData.defineId(SleepBlanketEntity.class, EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Integer> FACING = SynchedEntityData.defineId(SleepBlanketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COLOR = SynchedEntityData.defineId(SleepBlanketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> VISIBLE = SynchedEntityData.defineId(SleepBlanketEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Optional<UUID>> MAID = SynchedEntityData.defineId(SleepBlanketEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Long> TUCK = SynchedEntityData.defineId(SleepBlanketEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> FOLD = SynchedEntityData.defineId(SleepBlanketEntity.class, EntityDataSerializers.LONG);
    private BlanketDrag drag;
    private long due;
    public static final int VALIDATE_INTERVAL = 10;
    public static final int LOAD_GRACE = 40;
    private ItemStack carpet = ItemStack.EMPTY;
    private boolean returnItem, returnedOrConsumed, releasing;

    public enum Source {MANUAL_PLAYER, AUTO_MAID_INVENTORY}

    private Source source = Source.MANUAL_PLAYER;
    private AutoMaidBlanket.SourceSlot sourceSlot = AutoMaidBlanket.SourceSlot.MAID_SLOT;
    private int originalSlot = -1;
    private long sleepSessionGeneration;
    private String bedDimension = "";
    private String pendingRelease = "";
    private long createdAt;
    private int loadGrace;

    public SleepBlanketEntity(EntityType<? extends SleepBlanketEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(BED, BlockPos.ZERO);
        entityData.define(FACING, Direction.NORTH.get3DDataValue());
        entityData.define(COLOR, DyeColor.WHITE.getId());
        entityData.define(VISIBLE, true);
        entityData.define(MAID, Optional.empty());
        entityData.define(TUCK, 0L);
        entityData.define(FOLD, 0L);
    }

    public void initialize(BlanketBed bed, EntityMaid maid, ItemStack stack, boolean shouldReturn) {
        entityData.set(BED, bed.head());
        entityData.set(FACING, bed.facing().get3DDataValue());
        entityData.set(MAID, Optional.of(maid.getUUID()));
        carpet = stack.copy();
        carpet.setCount(1);
        entityData.set(COLOR, BlanketCarpets.color(carpet).getId());
        returnItem = shouldReturn;
        bedDimension = level().dimension().location().toString();
        createdAt = level().getGameTime();
        setPos(bed.head().getX() + 0.5, bed.head().getY(), bed.head().getZ() + 0.5);
    }

    public BlanketBed bed() {
        return new BlanketBed(entityData.get(BED), Direction.from3DDataValue(entityData.get(FACING)));
    }

    public DyeColor color() {
        return DyeColor.byId(entityData.get(COLOR));
    }

    public boolean blanketVisible() {
        return entityData.get(VISIBLE);
    }

    public Optional<UUID> maidId() {
        return entityData.get(MAID);
    }

    void startRoutine(BlanketRoutine action, int delay) {
        // 取出地毯后才启动首次动作，之后只调整同一块布，不再触碰物品栏。
        long start = level().getGameTime() + delay;
        entityData.set(TUCK, action.clock(start));
        due = start + action.duration;
    }

    public long tuckStart() {
        return entityData.get(TUCK) >>> 3;
    }

    BlanketRoutine routine() {
        // 客户端到达终帧后保持该姿态，等服务端同时提交被角和结束标记，避免回弹一帧。
        return BlanketRoutine.at(entityData.get(TUCK));
    }

    public boolean tucking() {
        var active = routine();
        return active != BlanketRoutine.REST && !active.kick();
    }

    public boolean busy() {
        return routine() != BlanketRoutine.REST;
    }

    public BlanketFold fold() {
        return BlanketFold.unpack(entityData.get(FOLD));
    }

    public int grip() {
        return (int) (entityData.get(FOLD) >>> BlanketFold.GRIP_SHIFT) - 1;
    }

    void publish(BlanketFold fold, int grip) {
        entityData.set(FOLD, fold.held(grip));
        due = 0;
    }

    private void tidy(ServerLevel server) {
        if (drag != null || !blanketVisible() || isRemoved() || !SleepBlanketConfig.ENABLED.get()) return;
        long now = server.getGameTime();
        if (now < due) return;
        if (busy()) {
            publish(routine().finish(fold()), BlanketFold.NO_GRIP);
            entityData.set(TUCK, BlanketRoutine.REST.clock(tuckStart()));
        }
        if (due == 0) {
            due = now + BlanketRoutine.delay(fold(), random.nextFloat());
            return;
        }
        if (!(maidId().map(server::getEntity).orElse(null) instanceof EntityMaid maid)
                || !bed().contains(maid)) {
            due = now + VALIDATE_INTERVAL;
            return;
        }
        var action = BlanketRoutine.next(fold(), random.nextBoolean());
        if (action.kick()) startRoutine(action, 2);
        else AutoMaidBlanket.arrange(maid, this, action, true);
    }

    public void handlePull(ServerPlayer player, BlanketPullPacket request) {
        if (drag != null) {
            if (drag.advance(player, this, request)) drag = null;
        } else if (request.action() == BlanketPullPacket.Action.GRAB || request.action() == BlanketPullPacket.Action.COVER) {
            drag = BlanketDrag.begin(player, this, request);
        }
    }

    void commitManualSource() {
        returnItem = true;
    }

    /**
     * 仅在原槽位成功扣除后提交自动来源；此前失败只能撤销空事务，不能生成返还物。
     */
    void commitAutoSource(AutoMaidBlanket.SourceSlot slot, int index, long generation) {
        source = Source.AUTO_MAID_INVENTORY;
        sourceSlot = slot;
        originalSlot = index;
        sleepSessionGeneration = generation;
        returnItem = true;
    }

    public Source source() {
        return source;
    }

    public AutoMaidBlanket.SourceSlot sourceSlot() {
        return sourceSlot;
    }

    public int originalSlot() {
        return originalSlot;
    }

    public long sleepSessionGeneration() {
        return sleepSessionGeneration;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel server)) return;
        if (loadGrace > 0) loadGrace--;
        if (drag != null && tickCount % 4 == 0 && drag.expired(server, this)) {
            drag = null;
            publish(fold(), BlanketFold.NO_GRIP);
        }
        if (tickCount % VALIDATE_INTERVAL == 0) validate(server);
        tidy(server);
    }

    void validate(ServerLevel server) {
        if (isRemoved()) return;
        if (returnedOrConsumed) {
            discard();
            return;
        }
        var bed = bed();
        // 跨区块床必须两半都已加载；不以读取方块的方式强制加载。
        if (!server.hasChunkAt(bed.head()) || !server.hasChunkAt(bed.head().relative(bed.facing().getOpposite())))
            return;
        if (!pendingRelease.isEmpty()) {
            release(pendingRelease);
            return;
        }
        if (!SleepBlanketConfig.ENABLED.get()) {
            release("DISABLED");
            return;
        }
        if (!bedDimension.equals(server.dimension().location().toString())) {
            release("DIMENSION_CHANGED");
            return;
        }
        if (!bed.equals(BlanketBed.resolve(server, bed.head()))) {
            release("BED_INVALID");
            return;
        }
        Entity actual = maidId().map(server::getEntity).orElse(null);
        if (actual == null && loadGrace > 0) return;
        if (!(actual instanceof EntityMaid maid)) {
            release("MAID_MISSING");
            return;
        }
        if (!bed.contains(maid)) release(maid.isSleeping() ? "MAID_LEFT_BED" : "MAID_WOKE_UP");
    }

    void release(String reason) {
        if (!(level() instanceof ServerLevel server) || returnedOrConsumed || releasing || isRemoved()) return;
        if (!server.hasChunkAt(bed().head())) return;
        releasing = true;
        pendingRelease = reason;
        entityData.set(VISIBLE, false);
        try {
            boolean hadCarpet = returnItem && !carpet.isEmpty();
            String returnedTo = "NONE";
            if (returnItem && !carpet.isEmpty()) {
                if (source == Source.AUTO_MAID_INVENTORY) {
                    Entity actual = maidId().map(server::getEntity).orElse(null);
                    if (actual instanceof EntityMaid maid) {
                        var result = AutoMaidBlanket.returnToMaid(maid, sourceSlot, originalSlot, carpet);
                        carpet = result.remaining();
                        returnedTo = result.target();
                    }
                }
                if (!carpet.isEmpty()) {
                    ItemEntity drop = safeDrop(server);
                    if (drop == null) return;
                    drop.setDefaultPickUpDelay();
                    if (!server.addFreshEntity(drop)) return;
                    returnedTo = "BED_DROP";
                }
            }
            returnedOrConsumed = true;
            if (source == Source.AUTO_MAID_INVENTORY)
                LOG.debug("[auto-blanket] returned reason={} maid={} bed={} generation={} source={} slot={} target={} returned={}",
                        reason, maidId(), bed().head(), sleepSessionGeneration, sourceSlot, originalSlot, returnedTo, hadCarpet);
            else
                LOG.debug("[sleep-blanket] removed reason={} maid={} bed={} returned={}", reason, maidId(), bed().head(), hadCarpet);
            carpet = ItemStack.EMPTY;
            discard();
        } finally {
            releasing = false;
        }
    }

    private ItemEntity safeDrop(ServerLevel server) {
        var center = bed().center();
        var facing = bed().facing();
        double[][] offsets = {{0, 0}, {-facing.getStepX(), -facing.getStepZ()}, {facing.getStepZ(), -facing.getStepX()}, {-facing.getStepZ(), facing.getStepX()}};
        for (int up = 0; up < 3; up++)
            for (double[] offset : offsets) {
                double x = center.x + offset[0], y = bed().head().getY() + 1.05 + up, z = center.z + offset[1];
                if (!server.hasChunkAt(BlockPos.containing(x, y, z))) continue;
                ItemEntity candidate = new ItemEntity(server, x, y, z, carpet.copy());
                if (server.noCollision(candidate, candidate.getBoundingBox())) return candidate;
            }
        // 被方块完全封住时保留存档内物品，下一次验证再尝试，不强制加载或吞掉地毯。
        return null;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.put("Bed", NbtUtils.writeBlockPos(bed().head()));
        tag.putInt("Facing", bed().facing().get3DDataValue());
        maidId().ifPresent(id -> tag.putUUID("Maid", id));
        tag.putString("Dimension", bedDimension);
        tag.put("Carpet", carpet.save(new CompoundTag()));
        tag.putBoolean("ReturnItem", returnItem);
        tag.putBoolean("ReturnedOrConsumed", returnedOrConsumed);
        tag.putBoolean("Visible", blanketVisible());
        tag.putString("PendingRelease", pendingRelease);
        tag.putLong("CreatedAt", createdAt);
        // 区块卸载保留四角，绝不把临时的提拉、锁定玩家或自盖动作带到下次加载。
        tag.putLong("BlanketFold", fold().pack());
        tag.putString("BlanketSource", source.name());
        tag.putString("AutoSourceSlot", sourceSlot.name());
        tag.putInt("AutoOriginalSlot", originalSlot);
        tag.putLong("SleepSessionGeneration", sleepSessionGeneration);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(BED, NbtUtils.readBlockPos(tag.getCompound("Bed")));
        Direction facing = Direction.from3DDataValue(tag.getInt("Facing"));
        entityData.set(FACING, (facing.getAxis().isHorizontal() ? facing : Direction.NORTH).get3DDataValue());
        entityData.set(MAID, tag.hasUUID("Maid") ? Optional.of(tag.getUUID("Maid")) : Optional.empty());
        bedDimension = tag.getString("Dimension");
        carpet = ItemStack.of(tag.getCompound("Carpet"));
        if (!carpet.isEmpty()) carpet.setCount(1);
        DyeColor color = BlanketCarpets.color(carpet);
        entityData.set(COLOR, color == null ? DyeColor.WHITE.getId() : color.getId());
        returnItem = tag.getBoolean("ReturnItem");
        returnedOrConsumed = tag.getBoolean("ReturnedOrConsumed");
        entityData.set(VISIBLE, !tag.contains("Visible") || tag.getBoolean("Visible"));
        pendingRelease = tag.getString("PendingRelease");
        createdAt = tag.getLong("CreatedAt");
        drag = null;
        entityData.set(TUCK, 0L);
        publish(BlanketFold.unpack(tag.getLong("BlanketFold")), BlanketFold.NO_GRIP);
        // 旧存档没有来源字段时继续走玩家手动盖被的原床边掉落规则。
        source = "AUTO_MAID_INVENTORY".equals(tag.getString("BlanketSource")) ? Source.AUTO_MAID_INVENTORY : Source.MANUAL_PLAYER;
        sourceSlot = switch (tag.getString("AutoSourceSlot")) {
            case "MAIN_HAND" -> AutoMaidBlanket.SourceSlot.MAIN_HAND;
            case "OFF_HAND" -> AutoMaidBlanket.SourceSlot.OFF_HAND;
            default -> AutoMaidBlanket.SourceSlot.MAID_SLOT;
        };
        originalSlot = tag.contains("AutoOriginalSlot") ? tag.getInt("AutoOriginalSlot") : -1;
        sleepSessionGeneration = tag.getLong("SleepSessionGeneration");
        loadGrace = LOAD_GRACE;
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 64 * 64;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return bed().searchBox().inflate(0, 1, 0);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
