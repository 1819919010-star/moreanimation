package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.compat.network.BlanketPullPacket;
import com.github.JumDa5he.moreanimation.compat.network.BlanketPullPacket.Action;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** 命中实际被面才接管这次使用键；抓住后始终在初始高度的平面上计算牵引。 */
@EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT)
public final class BlanketInput {
    private static int sequence;
    private static boolean used;
    private static Hold active;

    private BlanketInput() {}

    private static final class Hold {
        final SleepBlanketEntity marker;
        final BlanketPick.Hit hit;
        final BlanketFold from;
        final int session;
        int age, amount, sent;
        double wheel;
        boolean moved;

        Hold(SleepBlanketEntity marker, BlanketPick.Hit hit) {
            this.marker = marker;
            this.hit = hit;
            from = marker.fold();
            session = sequence = sequence >= Integer.MAX_VALUE ? 1 : sequence + 1;
        }

        void send(Action action) {
            sent = amount;
            PacketDistributor.sendToServer(new BlanketPullPacket(marker.getId(), session, action,
                    hit.grip(), amount, hit.point()));
        }

        void sample(Minecraft mc) {
            var player = mc.player;
            var bed = marker.bed();
            Vec3 eye = player.getEyePosition(), view = player.getViewVector(1);
            var local = bed.local(eye);
            double delta = hit.travel(local, bed.local(eye.add(view)).subtract(local));
            if (Math.abs(delta) > .018 || wheel != 0) moved = true;
            double steps = (delta + wheel) * BlanketFold.UNIT;
            // 拉回领口时留一点吸附区，继续往枕头拉才能真正蒙过头。
            int start = from.opening(hit.grip());
            if (!BlanketFold.foot(hit.grip()) && Math.abs(start + steps) < 88) steps = -start;
            amount = moved ? (int) Math.round(Math.max(-BlanketFold.TRAVEL, Math.min(BlanketFold.TRAVEL, steps))) : 0;
        }
    }

    private static Hold pick(Minecraft mc) {
        var markers = BlanketSupport.markers();
        if (markers.isEmpty()) return null;
        var player = mc.player;
        Vec3 eye = player.getEyePosition(), view = player.getViewVector(1);
        double best = player.entityInteractionRange();
        SleepBlanketEntity chosen = null;
        BlanketPick.Hit closest = null;
        for (var marker : markers) {
            if (marker.level() != mc.level || marker.isRemoved() || !marker.blanketVisible()
                    || marker.distanceToSqr(player) > (best + 4) * (best + 4)) continue;
            var bed = marker.bed();
            var mesh = BlanketSupport.mesh(marker, mc.getTimer().getGameTimeDeltaPartialTick(false));
            if (mesh == null) continue;
            var local = bed.local(eye);
            var hit = BlanketPick.find(mesh, local,
                    bed.local(eye.add(view)).subtract(local), best);
            if (hit == null || !BlanketDrag.reachable(player, bed, hit.point())) continue;
            var id = marker.maidId().orElse(null);
            if (id == null || mc.level.getEntitiesOfClass(EntityMaid.class, bed.searchBox(),
                    maid -> id.equals(maid.getUUID()) && bed.contains(maid)
                            && (maid.getOwnerUUID() == null || maid.isOwnedBy(player))).isEmpty()) continue;
            if (mc.hitResult instanceof EntityHitResult other && !other.getEntity().getUUID().equals(id)
                    && other.getLocation().distanceTo(eye) < hit.distance()) continue;
            best = hit.distance();
            chosen = marker;
            closest = hit;
        }
        return chosen == null ? null : new Hold(chosen, closest);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void click(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        var mc = Minecraft.getInstance();
        if (!used) {
            if (event.getHand() != InteractionHand.MAIN_HAND || mc.player == null || mc.level == null
                    || mc.screen != null || !BlanketRenderConfig.RENDER.get() || !BlanketDrag.freeHand(mc.player)) return;
            var next = pick(mc);
            if (next == null) return;
            used = true;
            if (next.marker.busy()) {
                mc.player.displayClientMessage(Component.translatable("message.moreanimation.sleep_blanket.tucking"), true);
            } else if (mc.player.isShiftKeyDown() || mc.options.keyShift.isDown()) {
                next.send(Action.COVER);
            } else {
                active = next;
                next.send(Action.GRAB);
            }
        }
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (active == null || !Double.isFinite(event.getScrollDeltaY()) || event.getScrollDeltaY() == 0) return;
        var mc = Minecraft.getInstance();
        if (mc.screen != null || !mc.options.keyUse.isDown() || mc.player == null || !BlanketDrag.freeHand(mc.player)) return;
        active.wheel = Math.max(-1.5, Math.min(1.5, active.wheel + event.getScrollDeltaY() * .04));
        active.moved = true;
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            used = false;
            active = null;
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!used) return;
        var mc = Minecraft.getInstance();
        boolean down = mc.options.keyUse.isDown() && mc.screen == null && mc.level != null && mc.player != null;
        if (!down) used = false;
        var hold = active;
        if (hold == null) return;
        if (mc.player == null || hold.marker.level() != mc.level || hold.marker.isRemoved() || !hold.marker.blanketVisible()) {
            active = null;
            return;
        }
        boolean valid = mc.screen == null && BlanketRenderConfig.RENDER.get() && BlanketDrag.freeHand(mc.player)
                && BlanketDrag.reachable(mc.player, hold.marker.bed(), hold.hit.point());
        if (valid) hold.sample(mc);
        if (!valid || !down) {
            hold.send(valid && !hold.moved && hold.age <= 5 ? Action.FLIP : Action.RELEASE);
            active = null;
        } else {
            hold.age++;
            if (hold.amount != hold.sent || hold.age % 7 == 0) hold.send(Action.MOVE);
        }
    }

    @SubscribeEvent
    public static void hint(RenderGuiEvent.Post event) {
        var hold = active;
        var mc = Minecraft.getInstance();
        if (hold == null || hold.age < 4 || mc.options.hideGui || mc.screen != null) return;
        int grip = hold.hit.grip();
        int open = hold.from.pull(grip, hold.amount).opening(grip);
        int percent = Math.round(100f * Math.abs(open) / (open < 0 ? BlanketFold.HOOD : BlanketFold.LIMIT));
        boolean foot = BlanketFold.foot(grip);
        String prefix = "message.moreanimation.sleep_blanket.";
        var side = Component.translatable(prefix + (foot ? "foot" : "head"));
        var label = open < 0 ? Component.translatable(prefix + "hood", percent)
                : Component.translatable(prefix + (foot ? "drag_foot" : "drag"), side, percent);
        event.getGuiGraphics().drawCenteredString(mc.font, label, event.getGuiGraphics().guiWidth() / 2,
                event.getGuiGraphics().guiHeight() / 2 + 21, 0xfff5e8);
    }
}
