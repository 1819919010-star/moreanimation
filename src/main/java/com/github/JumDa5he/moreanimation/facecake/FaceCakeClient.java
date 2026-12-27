package com.github.JumDa5he.moreanimation.facecake;

import com.github.JumDa5he.moreanimation.client.ClientKeyMappings;
import com.github.JumDa5he.moreanimation.collision.client.BoneHitDebug;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 只保存当前客户端追踪状态；进食计时和物品消耗均由服务端决定。
 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class FaceCakeClient {
    private static final Map<UUID, Entry> STATES = new HashMap<>();
    private static final ItemParticleOption CRUMBS = new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.CAKE));
    private static ClientLevel world;
    private static long ticks;
    private static int attachedCount;
    private static boolean keyHeld, debug;
    private static UUID requestTarget;
    private static UUID probeTarget;
    private static int probeEntityId = -1;
    private static long requestDeadline;

    private static final class Entry {
        final FaceCakeSyncPacket packet;
        final long received;
        boolean resolved;

        Entry(FaceCakeSyncPacket packet) {
            this.packet = packet;
            received = ticks;
        }
    }

    private FaceCakeClient() {
    }

    @EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent
        public static void setup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
            FaceCakeSyncPacket.setClientReceiver(FaceCakeClient::accept);
        }
    }

    public static boolean has(EntityMaid maid) {
        if (maid == null || maid.level() != Minecraft.getInstance().level || !maid.isAlive()) return false;
        Entry entry = STATES.get(maid.getUUID());
        return entry != null && entry.packet.entityId() == maid.getId() && entry.packet.phase() != 0;
    }

    public static int stage(EntityMaid maid) {
        Entry entry = STATES.get(maid.getUUID());
        return entry == null ? 0 : entry.packet.biteStage();
    }

    /**
     * 未附着时只为手持蛋糕正在瞄准的一个目标准备已有脸部资料。
     */
    public static boolean wantsAnchors(EntityMaid maid) {
        return has(maid) || maid != null && maid.level() == Minecraft.getInstance().level
                && maid.isAlive() && !maid.isRemoved()
                && maid.getId() == probeEntityId && maid.getUUID().equals(probeTarget);
    }

    public static boolean debug() {
        return debug;
    }

    public static boolean debugKeyActive() {
        return attachedCount > 0;
    }

    public static boolean hasAnyOrProbe() {
        return attachedCount > 0 || probeTarget != null;
    }

    private static EntityMaid aimedMaid() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null || !mc.player.isAlive()
                || !(mc.player.getMainHandItem().is(Items.CAKE) || mc.player.getOffhandItem().is(Items.CAKE)))
            return null;
        if (!(mc.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof EntityMaid maid)
                || !maid.isAlive() || maid.isRemoved() || maid.level() != mc.level
                || !mc.player.getUUID().equals(maid.getOwnerUUID()) || mc.player.distanceToSqr(maid) > 9
                || !mc.player.hasLineOfSight(maid)) return null;
        return maid;
    }

    public static void accept(FaceCakeSyncPacket packet) {
        checkWorld();
        if (world == null || !world.dimension().location().equals(packet.dimension())
                || packet.phase() < 0 || packet.phase() > 2 || packet.biteStage() < 0 || packet.biteStage() > 6
                || packet.generation() < 0 || packet.feedback() < FaceCakeSyncPacket.SILENT
                || packet.feedback() > FaceCakeSyncPacket.BRUSH) return;
        Entry old = STATES.get(packet.maid());
        if (old != null && old.packet.generation() >= packet.generation()) return;
        var entity = world.getEntity(packet.entityId());
        if (entity != null && (!(entity instanceof EntityMaid) || !entity.getUUID().equals(packet.maid()))) return;
        Entry entry = new Entry(packet);
        if (old != null && old.packet.phase() != 0) attachedCount--;
        if (packet.phase() != 0) attachedCount++;
        STATES.put(packet.maid(), entry);
        if (entity instanceof EntityMaid maid) {
            entry.resolved = true;
            emit(maid, packet.feedback());
            if (packet.phase() == 0) FaceCakeRenderer.forget(packet.maid());
        }
    }

    private static void emit(EntityMaid maid, int feedback) {
        if (feedback < 1 || feedback > 3 || world == null) return;
        var center = FaceCakeRenderer.freshFaceCenter(maid);
        if (center == null) return;
        int count = feedback == 1 ? 8 : feedback == 2 ? 3 : 4;
        for (int i = 0; i < count; i++) {
            var random = world.random;
            world.addParticle(CRUMBS, center.x + (random.nextDouble() - .5) * .10,
                    center.y + (random.nextDouble() - .5) * .10, center.z + (random.nextDouble() - .5) * .10,
                    (random.nextDouble() - .5) * .04, .025 + random.nextDouble() * .02,
                    (random.nextDouble() - .5) * .04);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        checkWorld();
        ticks++;
        // 准星和遮挡每逻辑刻检查一次；渲染每只女仆时只比较身份。
        EntityMaid probe = aimedMaid();
        probeTarget = probe == null ? null : probe.getUUID();
        probeEntityId = probe == null ? -1 : probe.getId();
        boolean clicked = false;
        while (ClientKeyMappings.FACE_CAKE.consumeClick()) clicked = true;
        boolean down = ClientKeyMappings.FACE_CAKE.isDown();
        if (clicked && !keyHeld && Minecraft.getInstance().screen == null) {
            EntityMaid maid = aimedMaid();
            if (maid != null) {
                requestTarget = maid.getUUID();
                requestDeadline = ticks + 10;
            } else message("aim");
        }
        keyHeld = down;
        if (requestTarget != null) {
            EntityMaid maid = aimedMaid();
            if (maid == null || !requestTarget.equals(maid.getUUID())) requestTarget = null;
            else if (has(maid)) {
                message("already");
                requestTarget = null;
            } else if (FaceCakeRenderer.available(maid)) {
                PacketDistributor.sendToServer(new FaceCakeRequestPacket(new MaidRef(maid)));
                requestTarget = null;
            } else if (ticks >= requestDeadline) {
                message("unsupported");
                requestTarget = null;
            }
        }
        if (world == null || STATES.isEmpty()) return;
        var iterator = STATES.entrySet().iterator();
        while (iterator.hasNext()) {
            var item = iterator.next();
            Entry entry = item.getValue();
            var entity = world.getEntity(entry.packet.entityId());
            if (entity instanceof EntityMaid maid && maid.isAlive() && maid.getUUID().equals(item.getKey())) {
                if (!entry.resolved) {
                    entry.resolved = true;
                    // 追踪创建较晚时只接受状态，不补播已经发生的粒子。
                }
            } else if (entry.resolved || ticks - entry.received > 40) {
                if (entry.packet.phase() != 0) attachedCount--;
                FaceCakeRenderer.forget(item.getKey());
                iterator.remove();
            }
        }
    }

    private static void message(String suffix) {
        var player = Minecraft.getInstance().player;
        if (player != null)
            player.displayClientMessage(Component.translatable("message.moreanimation.face_cake." + suffix), true);
    }

    private static void checkWorld() {
        ClientLevel next = Minecraft.getInstance().level;
        if (next != world) {
            clear();
            world = next;
        }
    }

    public static void clear() {
        STATES.clear();
        attachedCount = 0;
        FaceCakeRenderer.clear();
        com.github.JumDa5he.moreanimation.client.tears.TearProfile.clear();
        com.github.JumDa5he.moreanimation.compat.ysm.YsmTearAnchors.clear();
        world = null;
        requestTarget = null;
        probeTarget = null;
        probeEntityId = -1;
        keyHeld = false;
        debug = false;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() == world) clear();
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel() == world && event.getEntity() instanceof EntityMaid maid) {
            Entry removed = STATES.remove(maid.getUUID());
            if (removed != null && removed.packet.phase() != 0) attachedCount--;
            FaceCakeRenderer.forget(maid.getUUID());
        }
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (BoneHitDebug.legacyShortcut(event)
                && Minecraft.getInstance().screen == null && attachedCount > 0) debug = !debug;
    }

    private static boolean clearingBrush(PlayerInteractEvent event, net.minecraft.world.entity.Entity target) {
        return event.getLevel().isClientSide() && target instanceof EntityMaid maid && has(maid)
                && event.getItemStack().is(ModItems.GROOMING_BRUSH.get())
                && event.getEntity().getUUID().equals(maid.getOwnerUUID())
                && event.getEntity().distanceToSqr(maid) <= 9 && event.getEntity().hasLineOfSight(maid);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void brush(PlayerInteractEvent.EntityInteract event) {
        if (clearingBrush(event, event.getTarget())) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void brushAt(PlayerInteractEvent.EntityInteractSpecific event) {
        if (clearingBrush(event, event.getTarget())) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }
}
