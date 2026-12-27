package com.github.JumDa5he.moreanimation.client.tears;

import com.github.JumDa5he.moreanimation.client.MaidSurfaceRenderSpace;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.CryReason;
import com.github.JumDa5he.moreanimation.compat.event.FaceInteractionEvent;
import com.github.JumDa5he.moreanimation.compat.network.CryingSyncPacket;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.*;

/**
 * 手动与自动来源统一由服务端同步，客户端只负责既有泪痕视觉。
 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class LocalTears {
    public static final int GROW_TICKS = 8, FADE_TICKS = 6, DROP_INTERVAL = 10, SNAPSHOT_MAX_AGE = 2;
    public static final float DROP_SCALE = .25f;
    private static final ResourceLocation TEXTURE = ModResources.id("textures/effect/tear.png");

    public record ModelKey(String backend, Object runtime, Object texture, Object revision) {
    }

    private record Snapshot(ModelKey key, TearProfile profile, Vec3[][] path, Vec3 width, Vec3 up,
                            Vec3 entityPosition, int light, long tick, long frame) {
    }

    private record Candidate(ModelKey key, TearProfile profile, Snapshot snapshot) {
    }

    private static final class State {
        final EntityMaid maid;
        String skin, texture;
        boolean ysm;
        long boundAt;
        final int form;
        final long start;
        final long[] nextDrop;
        boolean enabled = true, warnedUnsupported;
        final EnumMap<CryReason, Long> automatic = new EnumMap<>(CryReason.class);
        long stopped;
        ModelKey key;
        Snapshot snapshot;
        Candidate candidate;
        long candidateFrame = -1, drawn = -1;

        State(EntityMaid maid, long now) {
            this.maid = maid;
            form = MaidAnimationData.formMode(maid);
            start = now;
            nextDrop = new long[]{now + GROW_TICKS, now + GROW_TICKS + 5};
            bindSkin();
        }

        // 衣橱可以只替换客户端模型。换皮只作废旧坐标，来源、结束时间和滴落节奏仍属于同一只女仆。
        void bindSkin() {
            boolean useYsm = maid.isYsmModel();
            String id = useYsm ? maid.getYsmModelId() : maid.getModelId();
            String tex = useYsm ? maid.getYsmModelTexture() : null;
            if (ysm == useYsm && Objects.equals(skin, id) && Objects.equals(texture, tex)) return;
            ysm = useYsm;
            skin = id;
            texture = tex;
            boundAt = ticks;
            warnedUnsupported = false;
            key = null;
            snapshot = null;
            candidate = null;
            candidateFrame = -1;
        }
    }

    private record Pending(CryingSyncPacket packet, long received) {
    }

    private record Source(UUID maid, CryReason reason) {
    }

    private record ManualRequest(boolean enabled, long tick) {
    }

    private static final Map<UUID, ManualRequest> MANUAL_REQUESTS = new HashMap<>();
    private static final LinkedHashMap<Source, Pending> SYNC = new LinkedHashMap<>();
    private static final Map<UUID, State> STATES = new HashMap<>();

    public static void receive(CryingSyncPacket packet) {
        checkWorld();
        if (world == null || !world.dimension().location().equals(packet.dimension())) return;
        if (packet.end() != 0 && (packet.end() <= world.getGameTime() || packet.end() < packet.start())) return;
        // 同一来源只保留最后一次确认。极端情况下只淘汰最早的待匹配项。
        SYNC.putLast(new Source(packet.maid(), packet.reason()), new Pending(packet, ticks));
        if (SYNC.size() > 256) SYNC.pollFirstEntry();
        applySync();
    }

    private static void applySync() {
        var it = SYNC.values().iterator();
        while (it.hasNext()) {
            var pending = it.next();
            var p = pending.packet();
            if (ticks - pending.received() > 40 || p.end() != 0 && p.end() <= world.getGameTime()) {
                it.remove();
                continue;
            }
            if (!(world.getEntity(p.entityId()) instanceof EntityMaid maid)) continue;
            if (!maid.getUUID().equals(p.maid()) || !maid.isAlive()) {
                it.remove();
                continue;
            }
            // 沿用原包末尾的形态字段。实体与维度已核对，客户端实际绘制的皮肤名可以与服务端不同。
            if (p.end() != 0 && !p.model().endsWith("|" + MaidAnimationData.formMode(maid))) continue;
            it.remove();
            if (p.reason() == CryReason.MANUAL) MANUAL_REQUESTS.remove(p.maid());
            State s = STATES.get(maid.getUUID());
            if (p.end() == 0) {
                if (s != null) {
                    s.automatic.remove(p.reason());
                    refresh(s);
                }
                continue;
            }
            if (s == null || s.maid != maid || !s.enabled || s.form != MaidAnimationData.formMode(maid)) {
                s = new State(maid, ticks);
                STATES.put(maid.getUUID(), s);
            }
            s.automatic.put(p.reason(), p.end());
            refresh(s);
        }
    }

    private static void refresh(State s) {
        boolean next = s.automatic.values().stream().anyMatch(end -> end > world.getGameTime());
        if (s.enabled && !next) s.stopped = ticks;
        s.enabled = next;
    }

    private static ClientLevel world;
    private static long ticks;
    private static boolean debug;

    public static void clear() {
        STATES.clear();
        SYNC.clear();
        MANUAL_REQUESTS.clear();
        world = null;
        debug = false;
    }

    /**
     * 资源重载重建定位，不丢掉仍有效的服务器哭泣来源。
     */
    public static void reload() {
        if (world == null) return;
        STATES.replaceAll((id, old) -> {
            State fresh = new State(old.maid, ticks);
            fresh.automatic.putAll(old.automatic);
            refresh(fresh);
            return fresh;
        });
    }

    private static boolean manual(State state) {
        return state != null && state.automatic.getOrDefault(CryReason.MANUAL, 0L) > world.getGameTime();
    }

    private static void checkWorld() {
        ClientLevel level = Minecraft.getInstance().level;
        if (world != level) {
            clear();
            FaceInteractionEvent.clearClientFeedback();
            world = level;
        }
    }

    public static boolean hasStates() {
        return !STATES.isEmpty();
    }

    /**
     * 只读服务端已确认的来源，封口期间也能检查其逻辑寿命。
     */
    public static boolean sourceActive(EntityMaid maid, CryReason reason) {
        if (world == null || maid.level() != world) return false;
        var state = STATES.get(maid.getUUID());
        return state != null && state.maid == maid && state.automatic.getOrDefault(reason, 0L) > world.getGameTime();
    }

    private static boolean covered(EntityMaid maid) {
        var sack = com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid);
        return sack.active() && !sack.open();
    }

    public static boolean enabled(int id) {
        checkWorld();
        if (world == null || !(world.getEntity(id) instanceof EntityMaid maid)) return false;
        var state = STATES.get(maid.getUUID());
        return manual(state);
    }

    public static void toggle(int id) {
        checkWorld();
        var mc = Minecraft.getInstance();
        if (world == null || mc.player == null || !(world.getEntity(id) instanceof EntityMaid maid)
                || !maid.isAlive() || maid.isRemoved() || !mc.player.getUUID().equals(maid.getOwnerUUID())
                || mc.player.distanceToSqr(maid) > 256) {
            message("invalid");
            return;
        }
        State state = STATES.get(maid.getUUID());
        ManualRequest pending = MANUAL_REQUESTS.get(maid.getUUID());
        boolean enable = !(pending != null && ticks - pending.tick() < 40 ? pending.enabled() : manual(state));
        // 这里只记录尚未确认的按钮意图，不将其当作生效的哭泣状态。
        MANUAL_REQUESTS.put(maid.getUUID(), new ManualRequest(enable, ticks));
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new com.github.JumDa5he.moreanimation.moodvfx.ManualCryingPacket(id, maid.getUUID(), world.dimension().location(), enable));
        message(enable ? "on" : "off");
    }

    private static void message(String key) {
        var player = Minecraft.getInstance().player;
        if (player != null)
            player.displayClientMessage(Component.translatable("message.moreanimation.tears." + key), true);
    }

    public static boolean accepts(EntityMaid maid, MultiBufferSource buffers) {
        return STATES.containsKey(maid.getUUID()) && maid.level() == world && !maid.isInvisible() && !covered(maid)
                && EffectRenderContext.accepts(maid, buffers);
    }

    public static void capture(EntityMaid maid, ModelKey key, TearProfile profile, Matrix4f head, int light) {
        State state = STATES.get(maid.getUUID());
        if (state == null || state.maid != maid || covered(maid) || !EffectRenderContext.mainEntity(maid)) return;
        state.bindSkin();
        long frame = EffectRenderContext.frame();
        var previous = state.candidateFrame == frame ? state.candidate : null;
        // 同帧有效 YSM 后端优先；发光或重复绘制不推进时间，也不生成第二份泪痕。
        if (previous != null && (previous.key.backend.equals("ysm") || previous.key.backend.equals(key.backend)))
            return;
        Snapshot snapshot = null;
        if (profile != null && head != null && head.isFinite()) {
            Vec3 origin = MaidSurfaceRenderSpace.world(head.transformPosition(new Vector3f()));
            if (origin.distanceToSqr(maid.position()) < 25) {
                Vec3[][] points = new Vec3[2][profile.points()];
                for (int eye = 0; eye < 2; eye++)
                    for (int i = 0; i < points[eye].length; i++)
                        points[eye][i] = MaidSurfaceRenderSpace.world(head.transformPosition(profile.point(eye, i)));
                // 点使用完整仿射变换；方向用变换后两点的差，不再叠加相机或实体位移。
                Vec3 width = MaidSurfaceRenderSpace.world(head.transformPosition(new Vector3f(profile.width() / 16, 0, 0))).subtract(origin);
                Vec3 up = MaidSurfaceRenderSpace.world(head.transformPosition(new Vector3f(0, 1, 0))).subtract(origin).normalize();
                snapshot = new Snapshot(key, profile, points, width, up, maid.position(), light, ticks, frame);
            }
        }
        state.candidate = new Candidate(key, profile, snapshot);
        state.candidateFrame = frame;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        checkWorld();
        var mc = Minecraft.getInstance();
        if (world == null || mc.isPaused()) return;
        ticks++;
        applySync();
        MANUAL_REQUESTS.values().removeIf(request -> ticks - request.tick() > 40);
        Iterator<State> iterator = STATES.values().iterator();
        while (iterator.hasNext()) {
            State s = iterator.next();
            var maid = s.maid;
            if (!maid.isAlive() || maid.isRemoved() || maid.level() != world || world.getEntity(maid.getId()) != maid
                    || mc.player == null || s.form != MaidAnimationData.formMode(maid)) {
                iterator.remove();
                continue;
            }
            s.bindSkin();
            s.automatic.values().removeIf(end -> end <= world.getGameTime());
            refresh(s);
            if (!s.enabled) {
                if (ticks - s.stopped >= FADE_TICKS) iterator.remove();
                continue;
            }
            if (s.key == null && ticks - s.boundAt > 40) {
                if (manual(s) && !s.warnedUnsupported) message("unsupported");
                s.warnedUnsupported = true;
                continue;
            }
            var snap = s.snapshot;
            if (covered(maid) || !fresh(snap, ticks) || maid.isInvisible() || snap.entityPosition.distanceToSqr(maid.position()) > .16
                    || snap.up.y < .5 && !com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid).open()) {
                // 缺帧或侧躺时重新安排下一滴，不在旧位置发滴，也不补发积压水滴。
                s.nextDrop[0] = ticks + DROP_INTERVAL;
                s.nextDrop[1] = ticks + DROP_INTERVAL + 5;
                continue;
            }
            for (int eye = 0; eye < 2; eye++)
                if (due(s.enabled, ticks, s.nextDrop[eye])) {
                    var p = snap.path[eye][snap.path[eye].length - 1];
                    // 共用原版水滴贴图的无水花下落粒子，避免落地再生成未缩小的蓝色水花。
                    var particle = mc.particleEngine.createParticle(ParticleTypes.FALLING_NECTAR, p.x, p.y, p.z, 0, -.015, 0);
                    if (particle != null) {
                        particle.setParticleSpeed(0, -.015, 0);
                        particle.setColor(.30f, .65f, .95f);
                        particle.scale(DROP_SCALE);
                        particle.setLifetime(30);
                    }
                    s.nextDrop[eye] = ticks + DROP_INTERVAL;
                }
        }
    }

    static boolean fresh(Snapshot snapshot, long now) {
        return snapshot != null && now - snapshot.tick <= SNAPSHOT_MAX_AGE && now >= snapshot.tick;
    }

    public static boolean due(boolean enabled, long now, long next) {
        return enabled && now >= next;
    }

    public static float growth(double age) {
        return (float) Mth.clamp(age / GROW_TICKS, 0, 1);
    }

    public static float fade(double age) {
        return (float) Mth.clamp(1 - age / FADE_TICKS, 0, 1);
    }

    private static final RenderType STRIP = RenderType.entityTranslucent(TEXTURE);

    public static void drawAttached(EntityMaid maid, PoseStack worldStack, MultiBufferSource buffers, float partial) {
        State s = STATES.get(maid.getUUID());
        if (s == null || s.maid != maid || !EffectRenderContext.accepts(maid, buffers) || s.candidateFrame != EffectRenderContext.frame() || s.drawn == s.candidateFrame)
            return;
        s.drawn = s.candidateFrame;
        Candidate c = s.candidate;
        if (c.profile == null || c.snapshot == null) {
            s.key = c.key;
            s.snapshot = null;
            if (manual(s) && !s.warnedUnsupported) message(c.profile == null ? "unsupported" : "changed");
            s.warnedUnsupported = true;
            return;
        }
        s.key = c.key;
        Snapshot snap = s.snapshot = c.snapshot;
        PoseStack.Pose pose = worldStack.last();
        Vec3 camera = EffectRenderContext.camera();
        double now = ticks + partial;
        float length = growth(now - s.start), alpha = s.enabled ? 1 : fade(now - s.stopped);
        alpha *= .78f + .03f * (float) Math.sin(now * .25);
        if (alpha <= 0) return;
        VertexConsumer v = buffers.getBuffer(STRIP);
        for (int eye = 0; eye < 2; eye++) {
            Vec3[] points = snap.path[eye];
            double total = 0;
            for (int i = 1; i < points.length; i++) total += points[i].distanceTo(points[i - 1]);
            double available = total * length, traveled = 0;
            for (int i = 1; i < points.length && available > traveled; i++) {
                Vec3 a = points[i - 1], b = points[i];
                double size = a.distanceTo(b);
                b = a.lerp(b, Math.min(1, (available - traveled) / Math.max(size, 1e-8)));
                Vec3 half = snap.width.scale(.5);
                quad(v, pose, camera, a.subtract(half), a.add(half), b.add(half), b.subtract(half), alpha, snap.light, 1, 1, 1);
                traveled += size;
            }
            if (debug) for (int i = 0; i < points.length; i++) {
                Vec3 p = points[i], x = snap.width.scale(.12), y = snap.up.scale(snap.width.length() * .12);
                quad(v, pose, camera, p.subtract(x).add(y), p.add(x).add(y), p.add(x).subtract(y), p.subtract(x).subtract(y), 1, snap.light,
                        i == 0 ? 1 : 0, i == points.length - 1 ? 1 : 0, i > 0 && i < points.length - 1 ? 1 : 0);
            }
        }

    }

    private static void quad(VertexConsumer v, PoseStack.Pose pose, Vec3 camera, Vec3 a, Vec3 b, Vec3 c, Vec3 d, float alpha, int light, float r, float g, float blue) {
        Vec3 normal = b.subtract(a).cross(d.subtract(a)).normalize();
        vertex(v, pose, a.subtract(camera), normal, 0, 0, alpha, light, r, g, blue);
        vertex(v, pose, b.subtract(camera), normal, 1, 0, alpha, light, r, g, blue);
        vertex(v, pose, c.subtract(camera), normal, 1, 1, alpha, light, r, g, blue);
        vertex(v, pose, d.subtract(camera), normal, 0, 1, alpha, light, r, g, blue);
    }

    private static void vertex(VertexConsumer v, PoseStack.Pose pose, Vec3 p, Vec3 normal, float u, float t, float alpha, int light, float r, float g, float b) {
        v.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(r, g, b, alpha).setUv(u, t).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (com.github.JumDa5he.moreanimation.facecake.FaceCakeClient.debugKeyActive()) return;
        if (com.github.JumDa5he.moreanimation.collision.client.BoneHitDebug.legacyShortcut(event)
                && Minecraft.getInstance().screen == null && !STATES.isEmpty()) debug = !debug;
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        if (!debug) return;
        var mc = Minecraft.getInstance();
        int y = 8;
        for (var s : STATES.values())
            if (s.snapshot != null) {
                event.getGuiGraphics().drawString(mc.font, Component.translatable("gui.moreanimation.tears.debug", s.maid.getName(), s.snapshot.profile.id(), s.key.backend(), s.snapshot.profile.head()), 8, y, 0xBCEEFF);
                y += 12;
            }
    }
}
