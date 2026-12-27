package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.client.gui.ExpressionScreen;
import com.github.JumDa5he.moreanimation.compat.network.StandingHandStatePacket;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmAnimationClip;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class StandingHandClient {
    public static final class State {
        public StandingHandStatePacket packet;
        public final StandingHandPose hands = new StandingHandPose();
        long seen;

        State(StandingHandStatePacket p, long now) {
            packet = p;
            seen = now;
        }
    }

    private static final Map<UUID, State> BY_MAID = new HashMap<>();
    private static final Map<UUID, State> STATES = new HashMap<>();
    private static Object world, resources;
    private static Map<String, YsmAnimationClip> playerClips = Map.of();

    public static State state(UUID id) {
        State owner = STATES.get(id);
        return owner == null ? BY_MAID.get(id) : owner;
    }

    public static boolean hasSessions() {
        return !STATES.isEmpty();
    }

    public static boolean active(UUID id) {
        var s = state(id);
        return s != null && s.packet.phase() > 0;
    }

    public static LivingEntity entity(UUID id) {
        return ClientEntityIndex.living(id);
    }

    public static void receive(StandingHandStatePacket p) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || p.phase() < -1 || p.phase() > 3 || !Float.isFinite(p.yaw())) return;
        if (world != mc.level) {
            clear();
            world = mc.level;
        }
        State s = STATES.get(p.player());
        if (p.phase() == -1) {
            if (s != null && s.packet.session().equals(p.session())) {
                clearMaid(s);
                STATES.remove(p.player());
            }
            return;
        }
        if (s != null && s.packet.session().equals(p.session()) && s.packet.since() > p.since()) return;
        if (s == null || !s.packet.session().equals(p.session())) {
            if (s != null) clearMaid(s);
            s = new State(p, mc.level.getGameTime());
            STATES.put(p.player(), s);
            BY_MAID.put(p.maid(), s);
            if (mc.player != null && mc.player.getUUID().equals(p.player()) && mc.screen instanceof ExpressionScreen)
                mc.setScreen(null);
        } else {
            s.packet = p;
            s.seen = mc.level.getGameTime();
        }
    }

    private static void clearMaid(State s) {
        BY_MAID.remove(s.packet.maid(), s);
    }

    private static void clear() {
        STATES.clear();
        BY_MAID.clear();
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) return;
        var state = BY_MAID.remove(event.getEntity().getUUID());
        if (state != null) STATES.remove(state.packet.player(), state);
    }

    public static double seconds(State s, float partial) {
        var l = Minecraft.getInstance().level;
        return l == null ? 0 : Math.max(0, (l.getGameTime() - s.packet.since() + partial) / 20.);
    }

    public static float weight(State s, float partial) {
        double t = seconds(s, partial);
        return s.packet.phase() == 0 ? 0 : s.packet.phase() == 1 ? (float) Math.min(1, t / .15) : s.packet.phase() == 3 ? (float) Math.min(1, Math.max(0, (1.25 - t) / .15)) : 1;
    }

    public static YsmAnimationClip playerClip(State s) {
        var rm = Minecraft.getInstance().getResourceManager();
        if (resources != rm) {
            resources = rm;
            try (var reader = rm.openAsReader(ModResources.id("animation/player_hold_hand.animation.json"))) {
                playerClips = YsmAnimationClip.read(reader, Set.of("player_hand_hold_start", "player_hand_hold_hold", "player_hand_hold_end"));
            } catch (Exception ex) {
                playerClips = Map.of();
                org.apache.logging.log4j.LogManager.getLogger().error("玩家牵手动画读取失败", ex);
            }
        }
        return playerClips.get(s.packet.phase() == 1 ? "player_hand_hold_start" : s.packet.phase() == 2 ? "player_hand_hold_hold" : "player_hand_hold_end");
    }

    public static boolean paired(Entity a, Entity b) {
        var s = state(a.getUUID());
        return s != null && (s.packet.player().equals(a.getUUID()) && s.packet.maid().equals(b.getUUID()) || s.packet.maid().equals(a.getUUID()) && s.packet.player().equals(b.getUUID()));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (world != mc.level) {
            clear();
            world = mc.level;
        }
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        STATES.values().removeIf(s -> {
            boolean stale = now - s.seen > 60;
            if (stale) clearMaid(s);
            return stale;
        });
        STATES.values().forEach(s -> {
            // 只调整当前画面的躯干，不改玩家的视线、输入或服务端朝向。
            if (s.packet.phase() > 0) {
                var player = mc.level.getPlayerByUUID(s.packet.player());
                if (player != null) {
                    float error = Mth.wrapDegrees(s.packet.yaw() - player.yBodyRot);
                    player.yBodyRot += Mth.clamp(error, -18f, 18f);
                }
            }
            if (s.packet.phase() > 0 && entity(s.packet.maid()) instanceof EntityMaid maid) {
                float yaw = Mth.wrapDegrees(s.packet.yaw() + 180);
                maid.setYRot(yaw);
                maid.setYBodyRot(yaw);
                maid.setYHeadRot(yaw);
            }
        });
    }
}
