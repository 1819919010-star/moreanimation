package com.github.JumDa5he.moreanimation.facecake;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.event.ConfirmedMaidDeathEvent;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.core.ModDamageTypes;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 只管理附着物；不取得身体动作、导航或互动会话的控制权。
 */
@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class FaceCakeServer {
    public static final double MAX_DISTANCE = 3;
    public static final int REQUEST_COOLDOWN_TICKS = 10;
    private static final Map<UUID, Long> REQUEST_TICKS = new HashMap<>();

    private record AttachmentDamage(UUID maid, DamageSource source) {
    }

    private static final ThreadLocal<AttachmentDamage> ATTACHMENT_DAMAGE = new ThreadLocal<>();

    public static FaceCakeState state(EntityMaid maid) {
        return FaceCakeState.read(maid.getPersistentData());
    }

    public static boolean hasCake(EntityMaid maid) {
        return state(maid).attached();
    }

    /**
     * 只豁免这一击对既有互动的普通受击取消；真实扣血与死亡流程不变。
     */
    public static boolean isAttachmentDamage(EntityMaid maid, DamageSource source) {
        AttachmentDamage current = ATTACHMENT_DAMAGE.get();
        return current != null && current.source == source && current.maid.equals(maid.getUUID());
    }

    public static boolean request(ServerPlayer player, int entityId) {
        if (player == null) return false;
        long now = player.serverLevel().getGameTime();
        Long previous = REQUEST_TICKS.get(player.getUUID());
        if (previous != null && now >= previous && now - previous < REQUEST_COOLDOWN_TICKS) return false;
        REQUEST_TICKS.put(player.getUUID(), now);
        if (!FaceCakeConfig.ENABLED.get()) return fail(player, "disabled");
        if (!(player.serverLevel().getEntity(entityId) instanceof EntityMaid maid)) return fail(player, "target");
        String invalid = invalidTarget(player, maid);
        if (invalid != null) return fail(player, invalid);
        InteractionHand hand = player.getMainHandItem().is(Items.CAKE) ? InteractionHand.MAIN_HAND
                : player.getOffhandItem().is(Items.CAKE) ? InteractionHand.OFF_HAND : null;
        if (hand == null) return fail(player, "need_cake");
        FaceCakeState before = state(maid);
        if (before.attached()) return fail(player, "already");

        FaceCakeState attached = before.attach();
        if (!attached.attached()) return fail(player, "unavailable");
        attached.write(maid.getPersistentData());
        if (!player.getAbilities().instabuild) player.getItemInHand(hand).shrink(1);
        DamageSource source = ModDamageTypes.playing(maid.level());
        AttachmentDamage previousDamage = ATTACHMENT_DAMAGE.get();
        ATTACHMENT_DAMAGE.set(new AttachmentDamage(maid.getUUID(), source));
        try {
            maid.hurt(source, 1.0F);
        } finally {
            if (previousDamage == null) ATTACHMENT_DAMAGE.remove();
            else ATTACHMENT_DAMAGE.set(previousDamage);
        }
        maid.level().playSound(null, maid.getX(), maid.getY(), maid.getZ(), SoundEvents.SLIME_BLOCK_PLACE,
                SoundSource.NEUTRAL, .45F, 1.25F);
        // 伤害可能自然致死，不能把死亡监听已经清除的附着重新同步回来。
        if (maid.isAlive() && !maid.isRemoved() && state(maid).generation() == attached.generation())
            send(maid, attached, FaceCakeSyncPacket.ATTACH);
        else clear(maid, "ENTITY_REMOVED", FaceCakeSyncPacket.SILENT);
        LogUtils.getLogger().debug("[face-cake] attach maid={} generation={}", maid.getUUID(), attached.generation());
        return true;
    }

    private static String invalidTarget(ServerPlayer player, EntityMaid maid) {
        if (!player.isAlive() || player.isRemoved() || player.isSpectator() || !maid.isAlive()
                || maid.isRemoved() || maid.isDeadOrDying() || maid.level() != player.level()) return "unavailable";
        if (!player.getUUID().equals(maid.getOwnerUUID())) return "owner";
        if (maid.distanceToSqr(player) > MAX_DISTANCE * MAX_DISTANCE) return "distance";
        if (!player.hasLineOfSight(maid)) return "blocked";
        return null;
    }

    private static boolean fail(ServerPlayer player, String reason) {
        player.displayClientMessage(Component.translatable("message.moreanimation.face_cake." + reason), true);
        return false;
    }

    public static InteractionResult brush(ServerPlayer player, EntityMaid maid, InteractionHand hand) {
        if (!player.getItemInHand(hand).is(ModItems.GROOMING_BRUSH.get()) || !hasCake(maid))
            return InteractionResult.PASS;
        String invalid = invalidTarget(player, maid);
        if (invalid != null) {
            fail(player, invalid);
            return InteractionResult.FAIL;
        }
        clear(maid, "BRUSH", FaceCakeSyncPacket.BRUSH);
        maid.level().playSound(null, maid.getX(), maid.getY(), maid.getZ(), SoundEvents.BRUSH_GENERIC,
                SoundSource.NEUTRAL, .5F, 1.1F);
        return InteractionResult.CONSUME;
    }

    public static void tick(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel) || !maid.getPersistentData().contains(FaceCakeState.NBT_KEY)) return;
        FaceCakeState old = state(maid);
        if (!old.attached()) return;
        if (!FaceCakeConfig.ENABLED.get()) {
            clear(maid, "CONFIG_DISABLED", FaceCakeSyncPacket.SILENT);
            return;
        }
        if (!maid.isAlive() || maid.isRemoved()) {
            clear(maid, "ENTITY_REMOVED", FaceCakeSyncPacket.SILENT);
            return;
        }
        FaceCakeState next = old.tick();
        next.write(maid.getPersistentData());
        if (next.generation() == old.generation()) return;
        boolean bite = old.phase() == FaceCakeState.EATING;
        if (bite) {
            maid.level().playSound(null, maid.getX(), maid.getY(), maid.getZ(), SoundEvents.GENERIC_EAT,
                    SoundSource.NEUTRAL, .45F, 1.0F + maid.getRandom().nextFloat() * .15F);
            LogUtils.getLogger().debug("[face-cake] {} maid={} biteStage={} generation={}",
                    next.attached() ? "bite" : "clear reason=EATEN", maid.getUUID(), next.biteStage(), next.generation());
        }
        send(maid, next, bite ? FaceCakeSyncPacket.BITE : FaceCakeSyncPacket.SILENT);
    }

    private static void clear(EntityMaid maid, String reason, int feedback) {
        FaceCakeState current = state(maid);
        if (!current.attached()) return;
        FaceCakeState empty = current.clear();
        empty.write(maid.getPersistentData());
        send(maid, empty, feedback);
        LogUtils.getLogger().debug("[face-cake] clear maid={} reason={} generation={}", maid.getUUID(), reason, empty.generation());
    }

    public static void clearDisabled(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels())
            for (var entity : level.getAllEntities())
                if (entity instanceof EntityMaid maid) clear(maid, "CONFIG_DISABLED", FaceCakeSyncPacket.SILENT);
    }

    private static FaceCakeSyncPacket packet(EntityMaid maid, FaceCakeState state, int feedback) {
        return new FaceCakeSyncPacket(maid.getId(), maid.getUUID(), maid.level().dimension().location(),
                state.generation(), state.phase(), state.biteStage(), feedback);
    }

    private static void send(EntityMaid maid, FaceCakeState state, int feedback) {
        if (maid.level() instanceof ServerLevel)
            MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid), packet(maid, state, feedback));
    }

    @SubscribeEvent
    public static void livingTick(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof EntityMaid maid && !maid.level().isClientSide) tick(maid);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof EntityMaid maid)
            consumeBrush(event, brush(player, maid, event.getHand()));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interactSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof EntityMaid maid)
            consumeBrush(event, brush(player, maid, event.getHand()));
    }

    private static void consumeBrush(PlayerInteractEvent event, InteractionResult result) {
        if (result != InteractionResult.PASS) {
            event.setCancellationResult(result);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof EntityMaid maid) {
            if (!FaceCakeConfig.ENABLED.get()) clear(maid, "CONFIG_DISABLED", FaceCakeSyncPacket.SILENT);
            FaceCakeState state = state(maid);
            if (state.attached() || state.generation() > 0)
                MoreAnimationNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet(maid, state, FaceCakeSyncPacket.SILENT));
        }
    }

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof EntityMaid maid
                && maid.getPersistentData().contains(FaceCakeState.NBT_KEY)) {
            // 加载时仅规范化本功能数据；未知版本或非法状态降级为空，不动其他持久数据。
            state(maid).write(maid.getPersistentData());
            if (!FaceCakeConfig.ENABLED.get()) clear(maid, "CONFIG_DISABLED", FaceCakeSyncPacket.SILENT);
        }
    }

    @SubscribeEvent
    public static void onConfirmedDeath(ConfirmedMaidDeathEvent event) {
        clear(event.maid(), "ENTITY_REMOVED", FaceCakeSyncPacket.SILENT);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof EntityMaid maid)) return;
        var reason = maid.getRemovalReason();
        // 区块卸载和换维度保留蛋糕及剩余时间，仅永久移除才真正删除状态。
        if (reason != null && reason.shouldDestroy()) clear(maid, "ENTITY_REMOVED", FaceCakeSyncPacket.SILENT);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        REQUEST_TICKS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        REQUEST_TICKS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        REQUEST_TICKS.clear();
        ATTACHMENT_DAMAGE.remove();
    }

    private FaceCakeServer() {
    }
}
