package com.github.JumDa5he.moreanimation.moodvfx.client;

import com.github.JumDa5he.moreanimation.client.MaidSurfaceRenderSpace;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.collision.client.BoneHitDebug;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualPacket;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualState.Effect;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualState.Snapshot;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 只遍历已收到效果的对象，逻辑刻发雨滴，绘制不改变服务端效果时间。
 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class MoodVisualClient {
    static final Map<UUID, Entry> STATES = new HashMap<>();
    private static ClientLevel world;
    private static long clientTick;
    private static boolean debug;

    static final class Entry {
        MoodVisualPacket packet;
        long received;
        Vec3 head, capturedPosition;
        float scale = 1;
        long drawnFrame = -1, visibleFrame = -1, anchorFrame = -1, visibleTick = -100, anchorTick = -100, nextRain;
        String backend = "fallback", model, ysmModel, ysmTexture;
        boolean ysm;
        boolean resolved;
        // 雨滴出生后保留世界坐标；固定八个槽位，不在渲染循环创建粒子集合。
        final double[] rainX = new double[8], rainY = new double[8], rainZ = new double[8];
        final int[] rainAge = new int[8];

        Entry(MoodVisualPacket p) {
            packet = p;
            received = clientTick;
            java.util.Arrays.fill(rainAge, 12);
        }
    }

    private MoodVisualClient() {
    }

    public static boolean hasStates() {
        return !STATES.isEmpty() && MoodVisualClientConfig.ENABLED.get();
    }

    private static boolean active(Entry e) {
        long now = world.getGameTime();
        for (int i = 0; i < e.packet.layers().size(); i++) if (e.packet.layers().get(i).active(now)) return true;
        return false;
    }

    static Snapshot activeLayer(MoodVisualPacket packet, Effect effect, long now) {
        for (int i = 0; i < packet.layers().size(); i++) {
            Snapshot layer = packet.layers().get(i);
            if (layer.effect() == effect && layer.active(now)) return layer;
        }
        return null;
    }

    private static void checkWorld() {
        var current = Minecraft.getInstance().level;
        if (world != current) {
            clear();
            world = current;
        }
    }

    public static void clear() {
        STATES.clear();
        MoodHeadAnchors.clear();
        world = null;
        clientTick = 0;
        debug = false;
    }

    /**
     * 重载只丢弃姿态和资源引用，保留服务器效果的原开始时间。
     */
    public static void reload() {
        MoodHeadAnchors.clear();
        for (Entry e : STATES.values()) {
            e.head = null;
            e.model = null;
            e.drawnFrame = e.anchorFrame = e.visibleFrame = -1;
            e.anchorTick = e.visibleTick = -100;
            e.nextRain = clientTick + 3;
            java.util.Arrays.fill(e.rainAge, 12);
        }
    }

    public static void accept(MoodVisualPacket packet) {
        checkWorld();
        if (world == null || !packet.dimension().equals(world.dimension().location())
                || packet.generation() < 0 || packet.duration() < 0
                || packet.startServerTick() < 0 || packet.startServerTick() > Long.MAX_VALUE - packet.duration()
                || packet.questionCount() < 0 || packet.questionCount() > 2) return;
        Entry old = STATES.get(packet.maid());
        if (old != null && old.packet.generation() >= packet.generation()) return;
        var entity = world.getEntity(packet.entityId());
        if (entity != null && (!(entity instanceof EntityMaid) || !entity.getUUID().equals(packet.maid()))) return;
        if (STATES.size() >= 512 && old == null) return;
        Entry next = old != null && old.packet.entityId() == packet.entityId() ? old : new Entry(packet);
        Snapshot previousCloud = old == null ? null : activeLayer(old.packet, Effect.SAD_RAIN_CLOUD, world.getGameTime());
        Snapshot currentCloud = activeLayer(packet, Effect.SAD_RAIN_CLOUD, world.getGameTime());
        // 其他来源变化不重建头部缓存，也不把同一朵云已落下的雨滴清空。
        if (previousCloud == null || currentCloud == null || previousCloud.startServerTick() != currentCloud.startServerTick()) {
            java.util.Arrays.fill(next.rainAge, 12);
            next.nextRain = clientTick;
        }
        next.packet = packet;
        next.received = clientTick;
        next.resolved |= entity instanceof EntityMaid;
        STATES.put(packet.maid(), next);
    }

    public static boolean wantsAnchors(EntityMaid maid, MultiBufferSource buffers) {
        if (!hasStates() || !EffectRenderContext.accepts(maid, buffers)
                || maid.level() != world || maid.isInvisible() || !maid.isAlive()) return false;
        Entry e = STATES.get(maid.getUUID());
        if (e == null || e.packet.entityId() != maid.getId() || !active(e)) return false;
        if (Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(maid.position()) > 48 * 48)
            return false;
        mark(maid, e);
        return true;
    }

    private static void mark(EntityMaid maid, Entry e) {
        if (!java.util.Objects.equals(e.model, maid.getModelId()) || e.ysm != maid.isYsmModel()
                || !java.util.Objects.equals(e.ysmModel, maid.getYsmModelId()) || !java.util.Objects.equals(e.ysmTexture, maid.getYsmModelTexture())) {
            e.head = null;
            e.anchorFrame = -1;
            e.model = maid.getModelId();
            e.ysm = maid.isYsmModel();
            e.ysmModel = maid.getYsmModelId();
            e.ysmTexture = maid.getYsmModelTexture();
            e.anchorTick = -100;
            e.nextRain = clientTick + 3;
            java.util.Arrays.fill(e.rainAge, 12);
        }
        e.visibleFrame = EffectRenderContext.frame();
        e.visibleTick = clientTick;
        if (e.anchorFrame != EffectRenderContext.frame()) e.scale = Mth.clamp(maid.getBbHeight() / 1.5f, .6f, 1.4f);
    }

    public static void capture(EntityMaid maid, Vec3 headTop, float scale, String backend) {
        Entry e = STATES.get(maid.getUUID());
        if (e == null || e.visibleFrame != EffectRenderContext.frame() || headTop == null || !Double.isFinite(headTop.x + headTop.y + headTop.z)
                || headTop.distanceToSqr(maid.position()) > 64 || !Float.isFinite(scale)) return;
        if (maid.isYsmModel() && !backend.equals("ysm") && !backend.equals("sack")) return;
        if (e.anchorFrame == EffectRenderContext.frame() && e.backend.equals("ysm")) return;
        e.head = headTop;
        e.capturedPosition = maid.position();
        e.scale = Mth.clamp(scale, .6f, 1.4f);
        e.backend = backend;
        e.anchorFrame = EffectRenderContext.frame();
        e.anchorTick = clientTick;
    }

    public static void captureSackFallback(EntityMaid maid, MultiBufferSource buffers, Matrix4f matrix,
                                           org.joml.Vector3f headCenter, float scale) {
        if (!wantsAnchors(maid, buffers)) return;
        Entry e = STATES.get(maid.getUUID());
        if (e.anchorFrame == EffectRenderContext.frame()) return;
        Vec3 worldHead = MaidSurfaceRenderSpace.world(matrix.transformPosition(headCenter));
        capture(maid, worldHead.add(0, .16f * scale, 0), scale, "sack");
    }

    public static void captureMissing(EntityMaid maid) {
        Entry e = STATES.get(maid.getUUID());
        if (e != null && e.visibleFrame == EffectRenderContext.frame() && e.anchorFrame != EffectRenderContext.frame()) {
            e.head = null;
            e.anchorTick = -100;
        }
    }

    /**
     * 在当前女仆的最终骨骼姿态和袋壳锚点就绪后，交给同一实体的材质缓冲。
     */
    public static void drawAttached(EntityMaid maid, PoseStack stack, MultiBufferSource buffers, float partial) {
        if (!wantsAnchors(maid, buffers)) return;
        Entry entry = STATES.get(maid.getUUID());
        long frame = EffectRenderContext.frame();
        if (entry.drawnFrame == frame) return;
        entry.drawnFrame = frame;
        MoodVisualRenderer.draw(maid, entry, partial, stack, buffers);
    }

    static Vec3 head(EntityMaid maid, Entry e, float partial) {
        if (e.anchorFrame == EffectRenderContext.frame() && e.anchorTick == clientTick && e.head != null) return e.head;
        if (e.head != null && clientTick - e.anchorTick <= 2 && e.capturedPosition.distanceToSqr(maid.position()) < .25)
            return e.head.add(maid.position().subtract(e.capturedPosition));
        return new Vec3(Mth.lerp(partial, maid.xo, maid.getX()),
                Mth.lerp(partial, maid.yo, maid.getY()) + maid.getBbHeight(), Mth.lerp(partial, maid.zo, maid.getZ()));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        checkWorld();
        var mc = Minecraft.getInstance();
        if (world == null || mc.isPaused()) return;
        clientTick++;
        var iterator = STATES.entrySet().iterator();
        while (iterator.hasNext()) {
            Entry e = iterator.next().getValue();
            var entity = world.getEntity(e.packet.entityId());
            if (!(entity instanceof EntityMaid maid) || !maid.getUUID().equals(e.packet.maid()) || !maid.isAlive() || maid.isRemoved()) {
                if (e.resolved || clientTick - e.received > 40) iterator.remove();
                continue;
            }
            e.resolved = true;
            if (!active(e)) {
                if (clientTick - e.received > 100) iterator.remove();
                continue;
            }
            for (int i = 0; i < 8; i++)
                if (e.rainAge[i] < 12) {
                    e.rainAge[i]++;
                    e.rainY[i] -= .019 + e.rainAge[i] * .0015;
                }
            if (!MoodVisualClientConfig.ENABLED.get() || activeLayer(e.packet, Effect.SAD_RAIN_CLOUD, world.getGameTime()) == null
                    || clientTick - e.visibleTick > 2 || maid.isInvisible()
                    || mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(maid.position()) > 32 * 32) {
                e.nextRain = clientTick + 3;
                java.util.Arrays.fill(e.rainAge, 12);
                continue;
            }
            if (clientTick >= e.nextRain) {
                e.nextRain = clientTick + 3;
                Vec3 origin = head(maid, e, 1).add(0, .45 * e.scale - .12 * e.scale, 0);
                for (int i = 0; i < 8; i++)
                    if (e.rainAge[i] >= 12) {
                        double angle = world.random.nextDouble() * Math.PI * 2, radius = Math.sqrt(world.random.nextDouble()) * .28 * e.scale;
                        e.rainX[i] = origin.x + Math.cos(angle) * radius;
                        e.rainY[i] = origin.y;
                        e.rainZ[i] = origin.z + Math.sin(angle) * radius;
                        e.rainAge[i] = 0;
                        break;
                    }
            }
        }
    }

    @SubscribeEvent
    public static void removed(EntityLeaveLevelEvent event) {
        if (event.getLevel() == world) STATES.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (!STATES.isEmpty() && BoneHitDebug.legacyShortcut(event)
                && Minecraft.getInstance().screen == null) debug = !debug;
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        if ((!debug && !MoodVisualClientConfig.DEBUG.get()) || world == null) return;
        int y = 40;
        var mc = Minecraft.getInstance();
        for (Entry e : STATES.values()) {
            var p = e.packet;
            String text = p.effect() + " / " + p.reason() + " sad=" + (p.sosad() || p.tears())
                    + " sosad=" + p.sosad() + " tears=" + p.tears() + " t=" + p.startServerTick() + ".."
                    + (p.duration() == 0 ? "∞" : p.startServerTick() + p.duration()) + " anchor="
                    + (e.anchorFrame == EffectRenderContext.frame() ? e.backend : "fallback") + " visible=" + (e.visibleFrame == EffectRenderContext.frame());
            text += " layers=" + p.layers().size();
            var target = world.getEntity(p.entityId());
            double distance = target == null ? Double.POSITIVE_INFINITY : mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(target.position());
            text += " LOD=" + (distance > 48 * 48 ? "off" : distance > 32 * 32 ? "icon" : "full");
            event.getGuiGraphics().drawString(mc.font, Component.literal(text), 8, y, 0xC8E6FF);
            y += 10;
            if (y > 140) break;
        }
    }
}
