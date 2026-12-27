package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker;
import com.github.JumDa5he.moreanimation.compat.event.TailStepEvent;
import com.github.JumDa5he.moreanimation.compat.network.*;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class TailStepClient {
    private static final Map<UUID, State> STEPS = new HashMap<>();
    private static final Map<UUID, State> TARGETS = new HashMap<>();

    private static final class State {
        final TailStepSyncPacket packet;
        Vec3 point;
        boolean planted;

        State(TailStepSyncPacket packet) {
            this.packet = packet;
            point = packet.point();
            planted = packet.fixed();
        }
    }

    public static void receive(TailStepSyncPacket packet) {
        var mc = Minecraft.getInstance();
        if (!packet.target().in(mc.level)) return;
        ClientMaidInbox.accept(packet.target(), maid -> {
            if (packet.ended()) {
                var state = STEPS.get(packet.player());
                if (state != null && state.packet.token().equals(packet.token())) remove(state);
                return;
            }
            var prior = STEPS.get(packet.player());
            var target = TARGETS.get(maid.getUUID());
            if (prior != null && (prior.packet.start() > packet.start()
                    || prior.packet.token().equals(packet.token()) && prior.planted && !packet.fixed())
                    || target != null && target.packet.start() > packet.start()) return;
            remove(prior);
            remove(target);
            var state = new State(packet);
            STEPS.put(packet.player(), state);
            TARGETS.put(maid.getUUID(), state);
        });
    }

    private static void remove(State state) {
        if (state == null) return;
        STEPS.remove(state.packet.player(), state);
        TARGETS.remove(state.packet.target().uuid(), state);
    }

    public static boolean paired(Entity a, Entity b) {
        if (STEPS.isEmpty()) return false;
        var state = STEPS.get(a instanceof Player ? a.getUUID() : b.getUUID());
        return state != null && state.packet.target().uuid().equals(a instanceof Player ? b.getUUID() : a.getUUID());
    }

    public static boolean active() { return !STEPS.isEmpty(); }
    public static boolean stepping(Player p) { return STEPS.containsKey(p.getUUID()); }

    public static boolean sampling(EntityMaid maid) {
        return !TARGETS.isEmpty() && TARGETS.containsKey(maid.getUUID());
    }

    public static Vec3 planted(EntityMaid maid) {
        var s = TARGETS.get(maid.getUUID());
        return s != null && s.planted ? s.point : null;
    }

    public static String selected(EntityMaid maid) {
        var s = TARGETS.get(maid.getUUID());
        return s == null ? null : s.packet.bone();
    }

    public static FootGoal goal(Player p, float partial) {
        var s = STEPS.get(p.getUUID());
        if (s == null || !s.packet.target().in(p.level())) return null;
        return new FootGoal(s.packet.left(), s.point, p.level().getGameTime() - s.packet.start() + partial);
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (event.getAction() == GLFW.GLFW_PRESS)
            press(InputConstants.getKey(event.getKey(), event.getScanCode()));
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        if (event.getAction() == GLFW.GLFW_PRESS)
            press(InputConstants.Type.MOUSE.getOrCreate(event.getButton()));
    }

    /** 在按键当帧拾取摆动的尾巴，并让服务端用本次瞄准方向复核命中。 */
    private static void press(InputConstants.Key key) {
        if (!ClientKeyMappings.TAIL_STEP.isActiveAndMatches(key)) return;
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.screen != null) return;
        var s = STEPS.get(p.getUUID());
        if (s != null) {
            PacketDistributor.sendToServer(new TailStepContactPacket(s.packet.token(), true, Vec3.ZERO));
            return;
        }
        if (!TailStepEvent.ready(p)) return;
        var hit = BoneHitPicker.pickTail(p, mc.getTimer().getGameTimeDeltaPartialTick(false));
        if (hit == null || hit.region() != HitRegion.TAIL || !TailStepEvent.near(p, hit.point(), 1.05)) {
            p.displayClientMessage(Component.translatable("message.moreanimation.tail_step.close"), true);
            return;
        }
        var origin = hit.snapshotOrigin();
        var claim = new ActivePushPullTarget.Claim(HitRegion.TAIL, hit.zone(), hit.point().subtract(origin),
                hit.pivot().subtract(origin), hit.local(), hit.snapshot(), ActivePushPullTarget.interactionStamp(hit.maid()),
                hit.distance(), hit.bone());
        // 本地身体朝向可能与视线或服务端上一刻的转身角度不同。两侧腿距中线相等，投影即为最近一侧。
        Vec3 contact = BoneHitPicker.stepPoint(hit.maid(), hit.bone());
        Vec3 delta = (contact == null ? hit.point() : contact).subtract(p.position());
        double yaw = Math.toRadians(p.yBodyRot);
        boolean left = delta.x * Math.cos(yaw) + delta.z * Math.sin(yaw) >= 0;
        p.connection.send(new ServerboundMovePlayerPacket.Rot(p.getYRot(), p.getXRot(), p.onGround()));
        PacketDistributor.sendToServer(new TailStepRequestPacket(new MaidRef(hit.maid()), claim, left));
    }

    /** 仅抬脚阶段读取本帧压缩后的尾段，踩实后不再随呼吸、摆尾或镜头抖动。 */
    @SubscribeEvent
    public static void measure(RenderLevelStageEvent event) {
        if (STEPS.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        for (State s : STEPS.values()) {
            if (s.planted) continue;
            var maid = s.packet.target().resolve(mc.level);
            if (maid == null) continue;
            double tick = maid.level().getGameTime() - s.packet.start() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
            var point = BoneHitPicker.stepPoint(maid, s.packet.bone());
            if (point != null) s.point = point;
            if (tick < TailStepEvent.LAND || point == null && tick < 19) continue;
            s.planted = true;
            if (mc.player != null && s.packet.player().equals(mc.player.getUUID()))
                PacketDistributor.sendToServer(new TailStepContactPacket(s.packet.token(), false,
                        s.point.subtract(maid.position())));
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() || STEPS.isEmpty()) return;
        if (event.getEntity() instanceof EntityMaid maid) remove(TARGETS.get(maid.getUUID()));
        if (event.getEntity() instanceof Player p) remove(STEPS.get(p.getUUID()));
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            STEPS.clear();
            TARGETS.clear();
        }
    }
}
