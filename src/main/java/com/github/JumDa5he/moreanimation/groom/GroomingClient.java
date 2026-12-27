package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.client.ClientEntityIndex;
import com.github.JumDa5he.moreanimation.client.ClientKeyMappings;
import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.JumDa5he.moreanimation.compat.network.GroomingBrushContactSyncPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingBrushPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingContactPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingInput;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.core.ModItems;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class GroomingClient {
    public record Surface(int index, String part, String bone, Vec3[] corners, Matrix4f parent, boolean movable,
                          Vec3 flow, Vector3f press, int tail, Reference reference, Vector3f[] localCorners) {
        public Surface(int index, String part, String bone, Vec3[] corners, Matrix4f parent, boolean movable, Vec3 flow, Vector3f press, int tail, Reference reference) {
            this(index, part, bone, corners, parent, movable, flow, press, tail, reference, null);
        }
    }

    public record Reference(GroomingTailPath path, Matrix4f finalToBase, Vec3 origin) {
        public double progress(Vec3 world) {
            Vec3 d = world.subtract(origin);
            var p = finalToBase.transformPosition(new Vector3f((float) d.x, (float) d.y, (float) d.z));
            return path.progress(origin.add(p.x, p.y, p.z));
        }
    }

    private static final BrushGrain GRAIN = new BrushGrain();
    private static int strokeId;
    private static boolean contactActive;
    private static UUID manifestSession;
    private static int manifestRevision = -1;
    private static UUID toolSession;
    private static boolean toolBrush;
    private static long contactTick = -1;

    public static void selectedTool(boolean brush) {
        var s = own();
        if (s == null) return;
        if (!s.session().equals(toolSession) || brush != toolBrush) {
            toolSession = s.session();
            toolBrush = brush;
            MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingInput(GroomingInput.SELECT_TOOL, s.session(), s.revision(), nextSequence(), brush ? 1 : 0, 0, 0, 0));
        }
    }

    private static Reference debugReference;
    private static double debugProgress = -1;

    private static void manifest() {
        var s = own();
        if (s == null || s.phase() != GroomingSession.POSED || !GroomingGeometry.ready(s.maid()) || surfaces.isEmpty() || (s.session().equals(manifestSession) && s.revision() == manifestRevision))
            return;
        Map<Integer, GroomingPartsPacket.Part> parts = new TreeMap<>();
        for (var v : surfaces) {
            int kind = GroomingParts.kind(v.part);
            if (kind > 0 && v.index >= 0 && v.index < GroomingPartsPacket.MAX_COUNT && v.part.length() <= GroomingPartsPacket.MAX_NAME)
                parts.putIfAbsent(v.index, new GroomingPartsPacket.Part(v.index, kind, v.tail, v.part));
        }
        if (parts.isEmpty()) return;
        MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingPartsPacket(s.session(), s.revision(), List.copyOf(parts.values())));
        manifestSession = s.session();
        manifestRevision = s.revision();
    }

    public record Hit(Surface surface, Vec3 point, Vec3 normal, int a, int b, int c, float u, float v) {
        public Hit(Surface surface, Vec3 point, Vec3 normal) {
            this(surface, point, normal, -1, -1, -1, 0, 0);
        }

        /**
         * 使用原始三角形的重心坐标，在模型转动之后仍可定位同一处毛尖。
         */
        public boolean materialPoint(Vector3f out) {
            var corners = surface.localCorners;
            if (a < 0 || corners == null) return false;
            out.set(corners[a]).mul(1 - u - v).fma(u, corners[b]).fma(v, corners[c]);
            return out.isFinite();
        }
    }

    public record View(Vec3 position, float yaw, float pitch) {
    }

    private static final class Response {
        final Vector3f previous = new Vector3f(), current = new Vector3f(), target = new Vector3f();
        int quietTicks;

        void tick() {
            previous.set(current);
            current.lerp(target, .38f);
            if (++quietTicks > 3) target.mul(.86f);
        }
    }

    private static final Map<UUID, Map<Integer, Response>> REACTIONS = new HashMap<>();
    private static final Map<UUID, Object> MODELS = new HashMap<>();
    private static final Matrix4f INVERSE = new Matrix4f();
    private static Vec3 camera = Vec3.ZERO;
    private static List<Surface> surfaces = List.of();
    private static long captured = -100, lastHeartbeat;
    private static ClientLevel world;
    private static UUID pendingReady;
    private static String stroke;
    private static Vec3 previous, brushPoint, brushNormal = new Vec3(0, 1, 0), brushDirection = new Vec3(1, 0, 0);
    private static int sequence;

    public static int nextSequence() {
        return ++sequence;
    }

    private static boolean flipPending, rotating;
    private static float desiredRotation = Float.NaN, sentRotation = Float.NaN;
    private static long lastRotationSend = -100;
    private static final Set<UUID> WAIT_READY = new HashSet<>();
    private static long inputAfter;

    public static boolean inputBlocked() {
        var s = own();
        var mc = Minecraft.getInstance();
        return s == null || s.phase() != GroomingSession.POSED || flipPending || rotating || Float.isFinite(desiredRotation) || mc.level == null || mc.level.getGameTime() < inputAfter;
    }

    public static Vec3 cameraPosition() {
        return camera;
    }

    private static double previousX = Double.NaN, previousY;
    private static long lastBrushTick = -1;
    private static CameraType savedCamera;
    private static UUID focusSession;
    private static boolean focusHair;
    private static Vec3 fixedFocus;

    private static void restoreCamera() {
        if (savedCamera != null) {
            Minecraft.getInstance().options.setCameraType(savedCamera);
            savedCamera = null;
        }
    }

    private static String debugPart = "";
    public static boolean debug;
    public static final float EAR_HIT_RADIUS_SCALE = 1.3f;

    public static GroomingPacket own() {
        var p = Minecraft.getInstance().player;
        if (p == null) return null;
        return GroomingView.own(p.getUUID());
    }

    public static EntityMaid maid(UUID id) {
        return ClientEntityIndex.maid(id);
    }

    public static void send(int kind) {
        var s = own();
        MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingInput(kind, s == null ? new UUID(0, 0) : s.session(), s == null ? 0 : s.revision(), 0, -1, 0, 0, 0));
    }

    public static void receive(GroomingPacket p) {
        checkWorld();
        var m = maid(p.maid());
        var old = GroomingSession.CLIENT.get(p.maid());
        if (p.phase() < 0) {
            WAIT_READY.remove(p.session());
            if (old == null || !old.session().equals(p.session())) return;
            GroomingView.remove(old);
            TRACKED_BRUSH.remove(p.maid());
            REACTIONS.remove(p.maid());
            GroomingTails.forget(p.maid());
            MODELS.remove(p.maid());
            GroomingGeometry.forget(p.maid());
            if (m != null) m.refreshDimensions();
            var mc = Minecraft.getInstance();
            if (mc.player != null && p.player().equals(mc.player.getUUID()) && p.phase() != GroomingSession.WAITING && (old.phase() != GroomingSession.WAITING)) {
                rotating = false;
                desiredRotation = sentRotation = Float.NaN;
                restoreCamera();
                resetStroke();
                surfaces = List.of();
                if (mc.screen instanceof GroomingScreen) mc.setScreen(null);
            }
            return;
        }
        if (old != null && old.session().equals(p.session()) && p.revision() < old.revision()) return;
        boolean changed = old == null || !old.session().equals(p.session()) || old.revision() != p.revision();
        if (changed || p.phase() != GroomingSession.POSED) TRACKED_BRUSH.remove(p.maid());
        if (changed) {
            GroomingTails.forget(p.maid());
            REACTIONS.remove(p.maid());
        }
        var local = Minecraft.getInstance();
        if (local.player != null && p.player().equals(local.player.getUUID()) && p.phase() != GroomingSession.WAITING && (changed || flipPending)) {
            if (p.rotationBlocked()) {
                desiredRotation = Float.NaN;
                if (local.screen instanceof GroomingScreen screen) screen.rotationRejected();
            } else if (Float.isFinite(desiredRotation) && java.lang.Math.abs(Mth.wrapDegrees(desiredRotation - p.rotation())) < .01)
                desiredRotation = Float.NaN;
            toolSession = null;
            contactTick = -1;
            flipPending = false;
            inputAfter = local.level == null ? 0 : local.level.getGameTime() + 6;
            resetStroke();
            GroomingTails.reset();
            surfaces = List.of();
            captured = -100;
            if (old == null || !old.session().equals(p.session())) {
                focusSession = null;
                fixedFocus = null;
            }
            if (local.screen instanceof GroomingScreen screen) screen.brushing = false;
        }
        GroomingView.put(p);
        if (m != null && (old == null || old.phase() != p.phase())) m.refreshDimensions();
        var mc = Minecraft.getInstance();
        if (mc.player != null && p.player().equals(mc.player.getUUID()) && p.phase() != GroomingSession.WAITING && !(mc.screen instanceof GroomingScreen)) {
            if (savedCamera == null) savedCamera = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.setScreen(new GroomingScreen());
        }
    }

    public static void valid(EntityMaid m, Object model) {
        var s = GroomingSession.CLIENT.get(m.getUUID());
        if (s == null) return;
        Object old = MODELS.putIfAbsent(m.getUUID(), model);
        if (old != null && old != model) {
            unsupported(m);
            return;
        }
        var player = Minecraft.getInstance().player;
        if (s.phase() == GroomingSession.WAITING && player != null && s.player().equals(player.getUUID()) && WAIT_READY.add(s.session())) {
            MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingInput(GroomingInput.READY, s.session(), s.revision(), 0, -1, 0, 0, 0));
        }
        var own = own();
        if (own != null && own.maid().equals(m.getUUID()) && !own.session().equals(pendingReady)) {
            pendingReady = own.session();
            send(GroomingInput.READY);
        }
    }

    public static void unsupported(EntityMaid m) {
        var s = GroomingSession.CLIENT.get(m.getUUID());
        var p = Minecraft.getInstance().player;
        if (s != null && p != null && s.player().equals(p.getUUID()))
            MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingInput(GroomingInput.MODEL_UNAVAILABLE, s.session(), s.revision(), 0, -1, 0, 0, 0));
    }

    public static void capture(EntityMaid m, Object model, List<Surface> next) {
        var s = own();
        if (s == null || !s.maid().equals(m.getUUID())) return;
        surfaces = List.copyOf(next);
        captured = m.level().getGameTime();
    }

    public static Vector3f reaction(UUID id, int part) {
        var r = REACTIONS.getOrDefault(id, Map.of()).get(part);
        return r == null ? new Vector3f() : new Vector3f(r.previous).lerp(r.current, Minecraft.getInstance().getFrameTime());
    }

    private static final Map<UUID, GroomingBrushContactSyncPacket> TRACKED_BRUSH = new HashMap<>();

    public static void brushContact(GroomingBrushContactSyncPacket p) {
        var s = GroomingSession.CLIENT.get(p.maid());
        if (!p.valid() || s == null || s.phase() != GroomingSession.POSED || !s.session().equals(p.session()) || s.revision() != p.revision())
            return;
        if (p.part() < 0) TRACKED_BRUSH.remove(p.maid());
        else TRACKED_BRUSH.put(p.maid(), p);
    }

    public static int trackedBrushPart(UUID maid, int tail) {
        var p = TRACKED_BRUSH.get(maid);
        var s = GroomingSession.CLIENT.get(maid);
        return p != null && s != null && s.phase() == GroomingSession.POSED && s.session().equals(p.session()) && s.revision() == p.revision() && p.tail() == tail ? p.part() : -1;
    }

    @SubscribeEvent
    public static void leaveBrushTracking(EntityLeaveLevelEvent e) {
        if (e.getLevel().isClientSide() && e.getEntity() instanceof EntityMaid maid)
            TRACKED_BRUSH.remove(maid.getUUID());
    }

    static int brushSegment(UUID id, String group, int[] parts) {
        var session = GroomingSession.CLIENT.get(id);
        var player = Minecraft.getInstance().player;
        if (session == null || session.phase() != GroomingSession.POSED || parts.length == 0) return -1;
        int part;
        if (player != null && session.player().equals(player.getUUID())) {
            if (collisionHit == null || stroke == null || !stroke.startsWith("tail/") || stroke.length() != group.length() + 5
                    || !stroke.regionMatches(5, group, 0, group.length())) return -1;
            part = collisionHit.surface.index;
        } else part = trackedBrushPart(id, parts[0]);
        if (part >= 0) for (int i = 0; i < parts.length; i++) if (parts[i] == part) return i;
        return -1;
    }

    public static void brush(GroomingBrushPacket p) {
        var s = GroomingSession.CLIENT.get(p.maid());
        if (s == null || !s.session().equals(p.session()) || s.revision() != p.revision()) return;
        var response = REACTIONS.computeIfAbsent(p.maid(), k -> new HashMap<>()).computeIfAbsent(p.part(), k -> new Response());
        response.target.set(p.x(), p.y(), p.z());
        response.quietTicks = 0;
    }

    public static void flip() {
        if (inputBlocked()) return;
        resetStroke();
        GroomingTails.release();
        var s = own();
        if (s != null) {
            GroomingTails.forget(s.maid());
            REACTIONS.remove(s.maid());
        }
        flipPending = true;
        send(GroomingInput.FLIP);
    }

    public static void beginRotation() {
        var s = own();
        if (s == null || s.phase() != GroomingSession.POSED || flipPending) return;
        resetStroke();
        GroomingTails.release();
        GroomingTails.forget(s.maid());
        REACTIONS.remove(s.maid());
        rotating = true;
        desiredRotation = Float.NaN;
        flipPending = true;
        MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingInput(GroomingInput.BEGIN_ROTATION, s.session(), s.revision(), nextSequence(), -1, 0, 0, 0));
    }

    public static void rotationTarget(float angle) {
        desiredRotation = (angle % 360 + 360) % 360;
    }

    public static void endRotation() {
        rotating = false;
        resetStroke();
    }

    private static void rotationTick() {
        var s = own();
        var mc = Minecraft.getInstance();
        if (s == null || s.phase() != GroomingSession.POSED || flipPending || !Float.isFinite(desiredRotation)) return;
        if (java.lang.Math.abs(Mth.wrapDegrees(desiredRotation - s.rotation())) < .01) {
            desiredRotation = Float.NaN;
            return;
        }
        long now = mc.level.getGameTime();
        if (now - lastRotationSend < 2) return;
        lastRotationSend = now;
        sentRotation = desiredRotation;
        flipPending = true;
        MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingInput(GroomingInput.ROTATE, s.session(), s.revision(), nextSequence(), -1, sentRotation, 0, 0));
    }

    public static Vec3 ray(double x, double y) {
        var w = Minecraft.getInstance().getWindow();
        Vector4f v = INVERSE.transform(new Vector4f((float) (x / w.getGuiScaledWidth() * 2 - 1), (float) (1 - y / w.getGuiScaledHeight() * 2), 1, 1));
        return java.lang.Math.abs(v.w) < 1e-8 ? Vec3.ZERO : new Vec3(v.x / v.w, v.y / v.w, v.z / v.w).normalize();
    }

    public static boolean hasBrush() {
        var p = Minecraft.getInstance().player;
        return GroomingSession.hasTool(p, ModItems.GROOMING_BRUSH.get());
    }

    public static void resetStroke() {
        var s = own();
        if (contactActive && s != null)
            MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingContactPacket(s.session(), s.revision(), nextSequence(), strokeId, -1, -1, false, -1, -1, 0, 0, 0));
        contactActive = false;
        stroke = null;
        collisionHit = null;
        previous = brushPoint = null;
        previousX = Double.NaN;
        GRAIN.reset();
        debugReference = null;
        debugProgress = -1;
    }

    public static Hit pick(double x, double y) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.getGameTime() - captured > 2) return null;
        Vec3 direction = ray(x, y);
        if (direction.lengthSqr() < 1e-8) return null;
        Vec3 end = camera.add(direction.scale(8));
        var obstruction = mc.level.clip(new ClipContext(camera, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        double nearest = obstruction.getType() == HitResult.Type.MISS ? 8 : camera.distanceTo(obstruction.getLocation());
        return GroomingPicker.pick(surfaces, camera, direction, nearest, stroke, point -> {
            var wall = mc.level.clip(new ClipContext(camera, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            return wall.getType() == HitResult.Type.MISS
                    || wall.getLocation().distanceToSqr(camera) + .0001 >= point.distanceToSqr(camera);
        });
    }

    private static Vector3f project(Vec3 point) {
        var mc = Minecraft.getInstance();
        Vec3 d = point.subtract(camera);
        var v = new Matrix4f(INVERSE).invert().transform(new Vector4f((float) d.x, (float) d.y, (float) d.z, 1));
        if (v.w <= .0001) return null;
        return new Vector3f((v.x / v.w + 1) * .5f * mc.getWindow().getGuiScaledWidth(), (1 - v.y / v.w) * .5f * mc.getWindow().getGuiScaledHeight(), v.z / v.w);
    }

    public static void drawEarDebug(GuiGraphics g) {
        var s = own();
        int color = GRAIN.direction == BrushGrain.Direction.WITH_GRAIN ? 0xFF66FF99 : GRAIN.direction == BrushGrain.Direction.AGAINST_GRAIN ? 0xFFFF8888 : 0xFFBBBBBB;
        var font = Minecraft.getInstance().font;
        g.drawString(font, String.format(Locale.ROOT, "progress %.3f / delta %.4f / +%.3f -%.3f", debugProgress, GRAIN.delta, GRAIN.forward, GRAIN.reverse), 8, 64, color);
        g.drawString(font, GRAIN.direction + " / pass=" + GRAIN.triggered + " / ticks=" + (s == null ? 0 : s.validBrushTicks()) + "/400", 8, 76, color);
        if (debugReference != null) {
            var points = debugReference.path.points;
            for (int i = 0; i < points.size(); i++) {
                var p = project(points.get(i));
                if (p == null) continue;
                g.fill((int) p.x - 2, (int) p.y - 2, (int) p.x + 2, (int) p.y + 2, color);
                if (i == 0 || i == points.size() - 1)
                    g.drawString(font, i == 0 ? "ROOT" : "TIP", (int) p.x + 3, (int) p.y, color);
                if (i > 0) for (int k = 1; k < 16; k++) {
                    var q = project(points.get(i - 1).lerp(points.get(i), k / 16.0));
                    if (q != null) g.fill((int) q.x, (int) q.y, (int) q.x + 1, (int) q.y + 1, color);
                }
            }
        }
        var centers = GroomingPicker.earCenters(surfaces);
        for (var entry : centers.entrySet()) {
            var p = project(entry.getValue());
            if (p == null) continue;
            float rx = 1, ry = 1;
            for (var surface : surfaces)
                if (surface.part.equals(entry.getKey())) for (var corner : surface.corners) {
                    var q = project(corner);
                    if (q != null) {
                        rx = java.lang.Math.max(rx, java.lang.Math.abs(q.x - p.x));
                        ry = java.lang.Math.max(ry, java.lang.Math.abs(q.y - p.y));
                    }
                }
            rx *= EAR_HIT_RADIUS_SCALE;
            ry *= EAR_HIT_RADIUS_SCALE;
            g.fill((int) p.x - 2, (int) p.y - 2, (int) p.x + 2, (int) p.y + 2, 0xFFFFFF66);
            for (int i = 0; i < 64; i++) {
                double a = i * java.lang.Math.PI / 32;
                int x = (int) (p.x + java.lang.Math.cos(a) * rx), y = (int) (p.y + java.lang.Math.sin(a) * ry);
                g.fill(x, y, x + 1, y + 1, 0xFF66FFCC);
            }
        }
    }

    private static void stroke(GroomingScreen screen) {
        var mc = Minecraft.getInstance();
        if (!screen.brushing || !hasBrush() || !screen.brushSelected()) {
            resetStroke();
            return;
        }
        double x = mc.mouseHandler.xpos() * screen.width / mc.getWindow().getScreenWidth(), y = mc.mouseHandler.ypos() * screen.height / mc.getWindow().getScreenHeight();
        if (screen.overTools(x, y)) {
            resetStroke();
            return;
        }
        brushAt(x, y);
    }

    private static void brushAt(double x, double y) {
        Hit hit = pick(x, y);
        if (hit == null) {
            resetStroke();
            return;
        }
        var s = own();
        var mc = Minecraft.getInstance();
        if (s == null || mc.level == null || !GroomingGeometry.ready(s.maid())) return;
        if (contactTick == mc.level.getGameTime()) return;
        contactTick = mc.level.getGameTime();
        if (stroke == null) {
            strokeId++;
            GRAIN.reset();
        }
        double to = hit.surface.reference == null ? -1 : hit.surface.reference.progress(hit.point), from = to;
        debugReference = hit.surface.reference;
        debugProgress = to;
        collisionHit = hit;
        stroke = hit.surface.part;
        debugPart = stroke + " / " + hit.surface.bone;
        brushPoint = hit.point;
        brushNormal = hit.normal;
        if (Double.isFinite(previousX) && java.lang.Math.hypot(x - previousX, y - previousY) > .5 && lastBrushTick != mc.level.getGameTime()) {
            // 在同一帧的切平面上投射前一个鼠标位置，排除尾巴自身运动造成的假刷动。
            float nx = (float) (previousX / mc.getWindow().getGuiScaledWidth() * 2 - 1), ny = (float) (1 - previousY / mc.getWindow().getGuiScaledHeight() * 2);
            Vector4f v = INVERSE.transform(new Vector4f(nx, ny, 1, 1));
            Vec3 ray = new Vec3(v.x / v.w, v.y / v.w, v.z / v.w).normalize();
            double denominator = ray.dot(hit.normal);
            if (java.lang.Math.abs(denominator) > 1e-5) {
                double distance = hit.point.subtract(camera).dot(hit.normal) / denominator;
                Vec3 delta = hit.point.subtract(camera.add(ray.scale(distance)));
                double length = delta.length();
                if (distance > 0 && length > .0008 && length < .35) {
                    brushDirection = delta.normalize();
                    if (hit.surface.reference != null) from = hit.surface.reference.progress(hit.point.subtract(delta));
                    Vector3f local;
                    if (hit.surface.part.startsWith("ear/"))
                        local = new Vector3f((float) java.lang.Math.min(1, .65 + length * 6), 0, 0);
                    else {
                        var inverse = new Matrix4f(hit.surface.parent).invert();
                        Vector3f origin = StandingHandRenderSpace.rendered(hit.point);
                        Vector3f flow = inverse.transformDirection(StandingHandRenderSpace.rendered(hit.point.add(hit.surface.flow)).sub(origin)).normalize();
                        Vector3f tangent = inverse.transformDirection(StandingHandRenderSpace.rendered(hit.point.add(delta)).sub(origin));
                        Vector3f normal = inverse.transformDirection(StandingHandRenderSpace.rendered(hit.point.add(hit.normal)).sub(origin)).normalize();
                        // 先回到父骨骼局部空间再求叉积，镜像缩放不会把弯曲方向翻反。
                        local = flow.cross(tangent.add(normal.mul((float) (-length * .25)))).normalize().mul((float) java.lang.Math.min(.48, .08 + length * 4));
                    }
                    if (hit.surface.movable && local.isFinite()) {
                        lastBrushTick = mc.level.getGameTime();
                        MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingInput(GroomingInput.STROKE, s.session(), s.revision(), nextSequence(), hit.surface.index, local.x, local.y, local.z));
                    }
                }
            }
        }
        previousX = x;
        previousY = y;
        boolean eligible = hit.surface.part.startsWith("tail/") || hit.surface.part.startsWith("hair/") || hit.surface.part.startsWith("scalp/");
        if (eligible) {
            if (from >= 0 && to >= 0) GRAIN.sample(to - from);
            else GRAIN.reset();
            var m = maid(s.maid());
            if (m == null) return;
            Vec3 point = hit.point.subtract(m.position());
            MoreAnimationNetwork.CHANNEL.sendToServer(new GroomingContactPacket(s.session(), s.revision(), nextSequence(), strokeId, hit.surface.index, hit.surface.tail, true, (float) from, (float) to, (float) point.x, (float) point.y, (float) point.z));
            contactActive = true;
        }

    }

    private static void checkWorld() {
        var mc = Minecraft.getInstance();
        if (world != mc.level) {
            restoreCamera();
            GroomingView.clear();
            TRACKED_BRUSH.clear();
            MODELS.clear();
            REACTIONS.clear();
            GroomingTails.clear();
            flipPending = false;
            rotating = false;
            desiredRotation = Float.NaN;
            WAIT_READY.clear();
            inputAfter = 0;
            surfaces = List.of();
            GroomingGeometry.clear();
            GroomingYsm.clear();
            resetStroke();
            pendingReady = null;
            lastHeartbeat = -100;
            captured = -100;
            world = mc.level;
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() || !(event.getEntity() instanceof EntityMaid maid)) return;
        var old = GroomingSession.CLIENT.get(maid.getUUID());
        if (old != null && old.target().id() == maid.getId()) receive(old.ended());
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        checkWorld();
        while (ClientKeyMappings.GROOMING.consumeClick())
            if (mc.player != null && mc.screen == null) send(GroomingInput.TOGGLE);
        if (mc.level == null) return;
        for (var values : REACTIONS.values()) values.values().forEach(Response::tick);
        var s = own();
        if (s != null) {
            GroomingFirstPerson.register();
            rotationTick();
            manifest();
            if (mc.level.getGameTime() - lastHeartbeat >= 20) {
                send(GroomingInput.HEARTBEAT);
                lastHeartbeat = mc.level.getGameTime();
            }
            var m = maid(s.maid());
            if (m == null || !m.isAlive() || !GroomingSession.model(m).equals(s.model())) {
                send(GroomingInput.EXIT);
                return;
            }
            if (mc.screen instanceof GroomingScreen screen) {
                selectedTool(screen.brushSelected());
                double x = mc.mouseHandler.xpos() * screen.width / mc.getWindow().getScreenWidth(), y = mc.mouseHandler.ypos() * screen.height / mc.getWindow().getScreenHeight();
                if (inputBlocked() || screen.overTools(x, y)) {
                    resetStroke();
                    GroomingTails.release();
                } else if (screen.mouseSelected()) {
                    resetStroke();
                    GroomingTails.update(x, y);
                } else stroke(screen);
            } else {
                selectedTool(false);
                resetStroke();
                GroomingTails.release();
            }
        }
    }

    public static View view(Vec3 firstPersonEye) {
        var s = own();
        var mc = Minecraft.getInstance();
        if (s == null || !(mc.screen instanceof GroomingScreen screen)) return null;
        var m = maid(s.maid());
        if (m == null) return null;
        double a = java.lang.Math.toRadians(s.yaw() + s.rotation());
        Vec3 focus = m.position().add(0, s.phase() == GroomingSession.PREPARING ? .8 : .2, 0);
        if (screen.hairFocus) focus = focus.add(java.lang.Math.cos(a) * .4, 0, java.lang.Math.sin(a) * .4);
        if (s.phase() >= GroomingSession.PLACING && mc.level.getGameTime() - captured <= 2) {
            List<Surface> selected = surfaces.stream().filter(v -> screen.hairFocus ? v.part.startsWith("scalp/") : v.part.startsWith("tail/")).toList();
            if (selected.isEmpty() && screen.hairFocus)
                selected = surfaces.stream().filter(v -> v.part.startsWith("hair/")).toList();
            if (!selected.isEmpty()) {
                Vec3 sum = Vec3.ZERO;
                int count = 0;
                for (var surface : selected)
                    for (var point : surface.corners) {
                        sum = sum.add(point);
                        count++;
                    }
                focus = sum.scale(1.0 / count);
            }
            // 观察点不追随刷动造成的小幅形变，防止压耳或点头带着镜头晃动。
            if (GroomingGeometry.ready(s.maid())) {
                if (!s.session().equals(focusSession) || focusHair != screen.hairFocus) {
                    focusSession = s.session();
                    focusHair = screen.hairFocus;
                    fixedFocus = focus;
                }
                if (fixedFocus != null) focus = fixedFocus;
            }
        }
        if (s.session().equals(focusSession) && focusHair == screen.hairFocus && fixedFocus != null) focus = fixedFocus;
        // 保持坐姿第一视角，稍抬高观察点；顶上有方块时限制抬升。
        Vec3 pos = firstPersonEye.add(0, .20, 0);
        var ceiling = mc.level.clip(new ClipContext(firstPersonEye, pos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (ceiling.getType() != HitResult.Type.MISS) pos = firstPersonEye.lerp(ceiling.getLocation(), .8);
        Vec3 d = focus.subtract(pos);
        float yaw = (float) java.lang.Math.toDegrees(java.lang.Math.atan2(-d.x, d.z)) + screen.viewYaw();
        float pitch = (float) -java.lang.Math.toDegrees(java.lang.Math.atan2(d.y, d.horizontalDistance())) + screen.viewPitch();
        return new View(pos, yaw, Mth.clamp(pitch, -85, 85));
    }

    @SubscribeEvent
    public static void hand(RenderHandEvent e) {
        if (own() != null && Minecraft.getInstance().screen instanceof GroomingScreen) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            INVERSE.set(e.getProjectionMatrix()).mul(e.getPoseStack().last().pose()).invert();
            camera = e.getCamera().getPosition();
        }
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && own() != null) {
            if (brushPoint != null) GroomingBrushRender.draw(e, brushPoint, brushNormal, brushDirection);
            if (debug) {
                var m = maid(own().maid());
                if (m != null) {
                    var p = e.getPoseStack();
                    p.pushPose();
                    var camera = e.getCamera().getPosition();
                    p.translate(-camera.x, -camera.y, -camera.z);
                    var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
                    var lines = buffers.getBuffer(RenderType.lines());
                    LevelRenderer.renderLineBox(p, lines, m.getBoundingBox(), 0, 1, 0, 1);
                    var support = m.position().add(0, GroomingSession.HEIGHT * .45, 0);
                    LevelRenderer.renderLineBox(p, lines, new AABB(support, support).inflate(.035), 1, 1, 0, 1);
                    if (brushPoint != null) {
                        LevelRenderer.renderLineBox(p, lines, new AABB(brushPoint, brushPoint).inflate(.02), 1, 0, 0, 1);
                        LevelRenderer.renderLineBox(p, lines, new AABB(brushPoint.add(brushDirection.scale(.15)), brushPoint.add(brushDirection.scale(.15))).inflate(.015), 0, 1, 1, 1);
                    }
                    p.popPose();
                    buffers.endBatch(RenderType.lines());
                }
            }
        }
    }

    public static String debugPart() {
        return debugPart;
    }

    /**
     * 只借用本地本次刷中表面和世界交点；结束或切换工具便失效。
     */
    public static Hit collisionHit(EntityMaid maid) {
        var session = GroomingSession.CLIENT.get(maid.getUUID());
        var player = Minecraft.getInstance().player;
        return session != null && player != null && session.player().equals(player.getUUID()) && stroke != null ? collisionHit : null;
    }

    private static Hit collisionHit;
}
