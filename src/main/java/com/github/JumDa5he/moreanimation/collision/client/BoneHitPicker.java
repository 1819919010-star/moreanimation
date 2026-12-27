package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget.Span;
import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import com.github.JumDa5he.moreanimation.client.TailStepClient;
import com.github.JumDa5he.moreanimation.compat.event.TailStepEvent;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;

@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class BoneHitPicker {
    private static final double EXTRA_ENVELOPE = 1.5, TIE = .0005;
    private static final Map<UUID, Slot> SLOTS = new LinkedHashMap<>(32, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Slot> eldest) {
            return size() > 64;
        }
    };
    private static boolean inspectEveryFrame;
    private static final Matrix4f ROOT = new Matrix4f();

    private BoneHitPicker() {
    }

    /**
     * 按键提交的是独立的世界交点、骨枢轴与骨局部交点，不向后续渲染帧借用矩阵。
     */
    public record Hit(EntityMaid maid, HitRegion region, Vec3 point, Vec3 pivot, Vec3 local,
                      double distance, long snapshot, String bone, Vec3 snapshotOrigin, ShapeType shape, Vec3 gripLocal,
                      int zone, int chainId, int index) {
    }

    public enum ShapeType {SPHERE, OBB, CAPSULE}

    /**
     * 外部只读，双缓冲仅在客户端渲染线程交换。局部单位形状坐标在 -1 至 1 之间。
     */
    public static final class Proxy {
        private final UUID id;
        private final String profile;
        private final BoneHitRig.Binding binding;
        private final BoneHitPose path, pivotPath;
        private final BoneHitBounds bounds;
        private long resolvedFrame = Long.MIN_VALUE;
        private Proxy predecessor;
        private Matrix4f world, inverse;
        private Matrix4f boneToUnit;
        private Vec3 origin = Vec3.ZERO;
        private float px, py, pz;
        private float bx, by, bz;
        private boolean ancestorPivot;
        private long tick;
        private boolean valid;
        private boolean inverseReady;

        Proxy(UUID id, String profile, BoneHitRig.Binding binding, BoneHitPose path, BoneHitPose pivotPath,
              BoneHitBounds bounds) {
            this.bounds = bounds;
            this.id = id;
            this.profile = profile;
            this.binding = binding;
            this.path = path;
            this.pivotPath = pivotPath;
        }

        public UUID maidId() {
            return id;
        }

        public HitRegion region() {
            return binding.shape().region();
        }

        public ShapeType shape() {
            return binding.shape().type();
        }

        public double capFraction() {
            var s = binding.shape();
            return Math.min(1, Math.min(s.rx(), s.rz()) / s.ry());
        }

        public String profile() {
            return profile;
        }

        public String bone() {
            return binding.bone().name();
        }

        public String parent() {
            return binding.bone().parent();
        }

        public int chainId() {
            return binding.part() == null ? 0 : binding.part().chainId();
        }

        public int index() {
            return binding.part() == null ? 0 : binding.part().index();
        }

        public int count() {
            return binding.part() == null ? 0 : binding.part().count();
        }

        public int zone() {
            return binding.part() == null ? 0 : binding.part().zone();
        }

        Vec3 parentPoint() {
            if (predecessor == null || predecessor.resolvedFrame != resolvedFrame || !predecessor.valid) return pivot();
            return predecessor.bone().equals(bone()) ? predecessor.center() : predecessor.pivot();
        }

        private int specificity() {
            return region().appendage() ? 3 : region().arm() || region().leg() ? 2 : region() == HitRegion.HEAD ? 1 : 0;
        }

        public long snapshot() {
            return tick;
        }

        public Vec3 center() {
            return world(0, 0, 0);
        }

        public Vec3 pivot() {
            return origin.add(px, py, pz);
        }

        /**
         * 由原头骨枢轴指向受力支点，单位为头骨局部空间的格。
         */
        public Vec3 pivotOffset() {
            return localDirection(px - bx, py - by, pz - bz);
        }

        public Vec3 world(double x, double y, double z) {
            return origin.add(world.m00() * x + world.m10() * y + world.m20() * z + world.m30(),
                    world.m01() * x + world.m11() * y + world.m21() * z + world.m31(),
                    world.m02() * x + world.m12() * y + world.m22() * z + world.m32());
        }

        Vec3 materialPoint(Vec3 local) {
            // 单位代理到骨空间的标定固定，只有实际被抓住的代理才缓存这个逆变换。
            if (boneToUnit == null) boneToUnit = new Matrix4f(binding.unitToBone()).invert();
            var m = boneToUnit;
            double x = m.m00() * local.x + m.m10() * local.y + m.m20() * local.z;
            double y = m.m01() * local.x + m.m11() * local.y + m.m21() * local.z;
            double z = m.m02() * local.x + m.m12() * local.y + m.m22() * local.z;
            m = world;
            return origin.add(bx + m.m00() * x + m.m10() * y + m.m20() * z,
                    by + m.m01() * x + m.m11() * y + m.m21() * z, bz + m.m02() * x + m.m12() * y + m.m22() * z);
        }

        Vec3 materialLocal(Vec3 point) {
            return localDirection(point.x - origin.x - bx, point.y - origin.y - by, point.z - origin.z - bz);
        }

        private void update(Matrix4f root, Vec3 entityOrigin, long gameTime) {
            valid = false;
            if (!path.visible) return;
            if (world == null) world = new Matrix4f();
            world.set(path.matrix(root));
            ancestorPivot = pivotPath != null;
            if (ancestorPivot) {
                var m = pivotPath.matrix(root);
                var n = binding.pivotBone();
                float x = n.x() / 16, y = n.y() / 16, z = n.z() / 16;
                px = m.m00()*x + m.m10()*y + m.m20()*z + m.m30();
                py = m.m01()*x + m.m11()*y + m.m21()*z + m.m31();
                pz = m.m02()*x + m.m12()*y + m.m22()*z + m.m32();
            }
            var b = binding.bone();
            world.translate(b.x() / 16, b.y() / 16, b.z() / 16);
            bx = world.m30();
            by = world.m31();
            bz = world.m32();
            if (!ancestorPivot) {
                float ax = binding.anchorX(), ay = binding.anchorY(), az = binding.anchorZ();
                px = bx + world.m00() * ax + world.m10() * ay + world.m20() * az;
                py = by + world.m01() * ax + world.m11() * ay + world.m21() * az;
                pz = bz + world.m02() * ax + world.m12() * ay + world.m22() * az;
            }
            world.mul(binding.unitToBone());
            if (!world.isFinite() || Math.abs(world.determinant3x3()) < 1.e-10f) return;
            inverseReady = false;
            valid = true;
            origin = entityOrigin;
            tick = gameTime;
        }

        private boolean prepareInverse() {
            if (!valid) return false;
            if (!inverseReady) {
                inverseReady = true;
                if (inverse == null) inverse = new Matrix4f();
                valid = world.invert(inverse).isFinite();
            }
            return valid;
        }

        /**
         * 没有颈骨时，取头底朝本帧胸口方向的四分之一头球半径。求交几何不受支点影响。
         */
        private void virtualNeck(Proxy chest) {
            if (ancestorPivot || !prepareInverse()) return;
            if (chest != null && chest.valid) {
                double x = chest.world.m30() - bx, y = chest.world.m31() - by, z = chest.world.m32() - bz;
                double u = inverse.m00() * x + inverse.m10() * y + inverse.m20() * z;
                double v = inverse.m01() * x + inverse.m11() * y + inverse.m21() * z;
                double w = inverse.m02() * x + inverse.m12() * y + inverse.m22() * z;
                double length = Math.sqrt(u * u + v * v + w * w);
                if (Double.isFinite(length) && length > 1.e-6) {
                    double f = Math.min(1, .25 / length);
                    px = bx + (float) (x * f);
                    py = by + (float) (y * f);
                    pz = bz + (float) (z * f);
                    return;
                }
            }
            float cap = -Math.signum(binding.shape().centerY()) * .25f;
            px = bx + cap * world.m10();
            py = by + cap * world.m11();
            pz = bz + cap * world.m12();
        }

        double intersect(Vec3 from, Vec3 dir, double reach) {
            if (!prepareInverse()) return Double.POSITIVE_INFINITY;
            double x = from.x - origin.x, y = from.y - origin.y, z = from.z - origin.z;
            double ox = inverse.m00() * x + inverse.m10() * y + inverse.m20() * z + inverse.m30();
            double oy = inverse.m01() * x + inverse.m11() * y + inverse.m21() * z + inverse.m31();
            double oz = inverse.m02() * x + inverse.m12() * y + inverse.m22() * z + inverse.m32();
            double dx = inverse.m00() * dir.x + inverse.m10() * dir.y + inverse.m20() * dir.z;
            double dy = inverse.m01() * dir.x + inverse.m11() * dir.y + inverse.m21() * dir.z;
            double dz = inverse.m02() * dir.x + inverse.m12() * dir.y + inverse.m22() * dir.z;
            double enter, exit;
            if (shape() == ShapeType.CAPSULE) return capsule(ox, oy, oz, dx, dy, dz, capFraction(), reach);
            if (shape() == ShapeType.SPHERE) {
                double a = dx * dx + dy * dy + dz * dz;
                double b = ox * dx + oy * dy + oz * dz;
                double disc = b * b - a * (ox * ox + oy * oy + oz * oz - 1);
                if (disc < 0 || a < 1.e-14) return Double.POSITIVE_INFINITY;
                double root = Math.sqrt(disc);
                enter = (-b - root) / a;
                exit = (-b + root) / a;
            } else {
                enter = Double.NEGATIVE_INFINITY;
                exit = Double.POSITIVE_INFINITY;
                for (int i = 0; i < 3; i++) {
                    double o = i == 0 ? ox : i == 1 ? oy : oz, d = i == 0 ? dx : i == 1 ? dy : dz;
                    if (Math.abs(d) < 1.e-12) {
                        if (Math.abs(o) > 1) return Double.POSITIVE_INFINITY;
                        continue;
                    }
                    double lo = (-1 - o) / d, hi = (1 - o) / d;
                    enter = Math.max(enter, Math.min(lo, hi));
                    exit = Math.min(exit, Math.max(lo, hi));
                    if (enter > exit) return Double.POSITIVE_INFINITY;
                }
            }
            double t = enter >= 0 ? enter : exit;
            return t >= 0 && t <= reach ? t : Double.POSITIVE_INFINITY;
        }

        /**
         * 在单位包络内求圆柱侧面和两个半球。保留射线的原始世界距离参数。
         */
        static double capsule(double x, double y, double z, double dx, double dy, double dz, double cap, double reach) {
            double end = 1 - cap;
            double a = dx * dx + dz * dz, b = x * dx + z * dz, c = x * x + z * z - 1;
            double best = roots(a, b, c, y, dy, -end, end, reach);
            double vy = dy / cap;
            for (int sign = -1; sign <= 1; sign += 2) {
                double center = sign * end, q = (y - center) / cap;
                double t = roots(a + vy * vy, b + q * vy, c + q * q, y, dy, sign < 0 ? -1 : end, sign < 0 ? -end : 1, reach);
                best = Math.min(best, t);
            }
            return best;
        }

        private static double roots(double a, double b, double c, double y, double dy, double lo, double hi, double reach) {
            double disc = b * b - a * c;
            if (a < 1.e-14 || disc < 0) return Double.POSITIVE_INFINITY;
            double root = Math.sqrt(disc);
            double t = (-b - root) / a;
            if (t >= 0 && t <= reach && y + dy * t >= lo - 1.e-8 && y + dy * t <= hi + 1.e-8) return t;
            t = (-b + root) / a;
            return t >= 0 && t <= reach && y + dy * t >= lo - 1.e-8 && y + dy * t <= hi + 1.e-8 ? t : Double.POSITIVE_INFINITY;
        }

        private Vec3 local(Vec3 contact) {
            return localDirection(contact.x - origin.x - px, contact.y - origin.y - py, contact.z - origin.z - pz);
        }

        private Vec3 localDirection(double x, double y, double z) {
            if (!prepareInverse()) return Vec3.ZERO;
            double u = inverse.m00() * x + inverse.m10() * y + inverse.m20() * z;
            double v = inverse.m01() * x + inverse.m11() * y + inverse.m21() * z;
            double w = inverse.m02() * x + inverse.m12() * y + inverse.m22() * z;
            var m = binding.unitToBone();
            return new Vec3(m.m00() * u + m.m10() * v + m.m20() * w, m.m01() * u + m.m11() * v + m.m21() * w,
                    m.m02() * u + m.m12() * v + m.m22() * w);
        }
    }

    private static final class Slot {
        final UUID id;
        final int entityId;
        final Object model, revision;
        final String modelId;
        final BoneHitRig.Profile profile;
        final BoneHitRig.Binding[] bindings;
        final Proxy[][] pages = new Proxy[2][];
        final BoneHitPose[] poses;
        final int bodyCount;
        final Matrix4f root = new Matrix4f();
        Vec3 origin;
        long sampledFrame;
        int head = -1, chest = -1;
        TailPin pin;
        String texture;
        boolean ysm;
        int form;
        int read;
        long lastFrame = Long.MIN_VALUE, lastTick = Long.MIN_VALUE;
        long sampledPhase = Long.MIN_VALUE;
        boolean lastExtras;
        Vec3 preview = Vec3.ZERO;

        Slot(EntityMaid maid, Object model, Object revision, BoneHitRig.Profile profile,
             BoneHitRig.Binding[] bindings, BoneHitRig.Binder reader) {
            this.model = model;
            this.revision = revision;
            this.profile = profile;
            modelId = modelId(maid, profile);
            id = maid.getUUID();
            entityId = maid.getId();
            this.bindings = bindings;
            for (int i = 0; i < bindings.length; i++) {
                if (bindings[i].shape().region() == HitRegion.HEAD) head = i;
                if (bindings[i].shape().region() == HitRegion.CHEST) chest = i;
            }
            // 先绑定人体，再接入耳尾。没有耳尾交互时，前一段已经包含完整的人体父链。
            var paths = new IdentityHashMap<BoneHitRig.Node, BoneHitPose>();
            var ordered = new ArrayList<BoneHitPose>();
            for (int i = 0; i < pages.length; i++) pages[i] = new Proxy[bindings.length];
            bindPaths(paths, ordered, reader, false);
            bodyCount = ordered.size();
            bindPaths(paths, ordered, reader, true);
            poses = ordered.toArray(BoneHitPose[]::new);
        }

        private void bindPaths(IdentityHashMap<BoneHitRig.Node, BoneHitPose> paths,
                               List<BoneHitPose> ordered, BoneHitRig.Binder reader, boolean extras) {
            for (int k = 0; k < bindings.length; k++) {
                var binding = bindings[k];
                if (binding.shape().region().appendage() != extras) continue;
                BoneHitPose path = null, pivot = null;
                var chain = binding.chain();
                for (int i = 0; i < chain.length; i++) {
                    var step = chain[i];
                    var pose = paths.get(step);
                    if (pose == null) {
                        pose = new BoneHitPose(path, reader.bind(step));
                        paths.put(step, pose);
                        ordered.add(pose);
                    }
                    path = pose;
                    if (i == binding.pivotIndex()) pivot = pose;
                }
                var bone = binding.bone();
                var bounds = BoneHitBounds.of(bone.x()/16, bone.y()/16, bone.z()/16, binding.unitToBone());
                for (var page : pages) {
                    var proxy = page[k] = new Proxy(id, profile.title, binding, path, pivot, bounds);
                    if (!extras) continue;
                    for (int n = k - 1; n >= 0; n--) {
                        var prev = page[n];
                        if (prev.region() == proxy.region() && prev.chainId() == proxy.chainId()) {
                            proxy.predecessor = prev;
                            break;
                        }
                    }
                }
            }
        }

        boolean resolve(Proxy proxy) {
            if (proxy.resolvedFrame == sampledFrame) return proxy.valid;
            proxy.resolvedFrame = sampledFrame;
            if (!lastExtras && proxy.region().appendage()) return proxy.valid = false;
            proxy.update(root, origin, lastTick);
            if (proxy.valid && !proxy.ancestorPivot && head >= 0 && pages[read][head] == proxy) {
                var torso = chest < 0 ? null : pages[read][chest];
                if (torso != null) resolve(torso);
                proxy.virtualNeck(torso);
            }
            return proxy.valid;
        }

        void capture(EntityMaid maid, PoseStack stack, float partial) {
            if (lastFrame == EffectRenderContext.frame()) return;
            long now = maid.level().getGameTime();
            var player = Minecraft.getInstance().player;
            var dynamics = CollisionForceState.tails(maid);
            boolean pressing = TailStepClient.sampling(maid);
            boolean extras = pressing || player != null && player.distanceToSqr(maid) < 16 && TailStepEvent.ready(player)
                    || BoneHitDebug.enabled() || dynamics != null && dynamics.external.active()
                    || player != null && player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty()
                    && maid.isOwnedBy(player) && !com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid).active();
            // 空闲时按实体错开采样，每刻保留一份最终姿态。按下修饰键、正在受力或调试时逐帧跟随。
            long phase = now + (partial + (entityId * 13 & 31) / 32f >= 1 ? 1 : 0);
            if (!pressing && !inspectEveryFrame && dynamics == null && phase == sampledPhase && lastExtras == extras
                    && form == MaidAnimationData.formMode(maid) && ysm == maid.isYsmModel()
                    && (!ysm || Objects.equals(texture, maid.getYsmModelTexture()))) {
                lastFrame = EffectRenderContext.frame();
                return;
            }
            Vec3 origin = maid.getPosition(partial);
            if (!StandingHandRenderSpace.modelRelativeToWorld(stack.last().pose(), origin, ROOT)) return;
            int next = 1 - read;
            var state = CollisionForceState.active(maid);
            preview = state != null && state.hold != null ? state.hold.projection.rendered : Vec3.ZERO;
            sampledPhase = phase;
            lastExtras = extras;
            int count = extras ? poses.length : bodyCount;
            for (int i = 0; i < count; i++) poses[i].capture();
            this.origin = origin;
            root.set(ROOT);
            sampledFrame = EffectRenderContext.frame();
            ysm = maid.isYsmModel();
            texture = maid.getYsmModelTexture();
            form = MaidAnimationData.formMode(maid);
            read = next;
            lastFrame = EffectRenderContext.frame();
            lastTick = now;
        }

        boolean current(EntityMaid maid) {
            long age = maid.level().getGameTime() - lastTick;
            return lastFrame >= 0 && EffectRenderContext.frame() - lastFrame <= 1 && age >= 0 && age <= 2
                    && entityId == maid.getId() && maid.isAlive() && !maid.isInvisible() && !maid.isRemoved()
                    && ysm == maid.isYsmModel() && (!ysm || Objects.equals(texture, maid.getYsmModelTexture()))
                    && form == MaidAnimationData.formMode(maid) && Objects.equals(modelId, modelId(maid, profile));
        }
    }

    private static String modelId(EntityMaid maid, BoneHitRig.Profile profile) {
        return profile == BoneHitRig.Profile.YSM ? maid.getYsmModelId() : maid.getModelId();
    }

    private static Slot matching(EntityMaid maid, Object model, Object revision, BoneHitRig.Profile profile) {
        Slot slot = SLOTS.get(maid.getUUID());
        return slot != null && slot.entityId == maid.getId() && slot.model == model && slot.revision == revision && slot.profile == profile
                && Objects.equals(slot.modelId, modelId(maid, profile)) ? slot : null;
    }

    private static Slot bind(EntityMaid maid, Object model, Object revision, BoneHitRig.Profile profile,
                             Supplier<BoneHitRig.Binding[]> factory, BoneHitRig.Binder reader) {
        BoneHitRig.Binding[] bindings = null;
        String id = modelId(maid, profile);
        for (var other : SLOTS.values()) {
            if (other.revision != revision || other.profile != profile || !Objects.equals(id, other.modelId)) continue;
            if (other.model == model || profile == BoneHitRig.Profile.GECKO
                    && BoneHitRig.sameGecko((AnimatedGeoModel) model, (AnimatedGeoModel) other.model)) {
                bindings = other.bindings;
                break;
            }
        }
        // 共享的标定不含任何可变骨骼。读取器、姿态、矩阵及双缓冲都属于当前女仆。
        if (bindings == null) bindings = factory.get();
        var slot = new Slot(maid, model, revision, profile, bindings, reader);
        SLOTS.put(maid.getUUID(), slot);
        return slot;
    }

    public static boolean wants(EntityMaid maid) {
        var mc = Minecraft.getInstance();
        if (!EffectRenderContext.mainEntity(maid) || mc.player == null || maid.level() != mc.level
                || !maid.isAlive() || maid.isInvisible() || maid.isRemoved()) return false;
        // 旁观者不一定在拾取范围内。只要正在绘制被踩的女仆，就需要同一帧的受压尾链。
        if (TailStepClient.sampling(maid)) return true;
        if ((!CollisionReactionConfig.ENABLED.get() || !CollisionReactionConfig.ACTIVE_ENABLED.get())
                && !(mc.player.distanceToSqr(maid) < 16 && TailStepEvent.ready(mc.player))) return false;
        double range = CollisionReactionConfig.ACTIVE_DISTANCE.get() + EXTRA_ENVELOPE + 2;
        var dynamics = CollisionForceState.tails(maid);
        if (mc.player.distanceToSqr(maid) > range * range && (dynamics == null || !dynamics.external.active())) {
            var hold = SustainedForcePose.frame(maid);
            double sessionRange = CollisionReactionConfig.SESSION_DISTANCE.get() + EXTRA_ENVELOPE + 2;
            if (hold == null || !hold.source().equals(mc.player.getUUID()) || mc.player.distanceToSqr(maid) > sessionRange * sessionRange)
                return false;
        }
        if (SLOTS.size() < 64 || SLOTS.containsKey(maid.getUUID())) return true;
        // 极端拥挤时保留仍在近处绘制的既有绑定，避免逐帧循环淘汰重绑同一批模型。
        return SLOTS.entrySet().iterator().next().getValue().lastFrame < EffectRenderContext.frame() - 2;
    }

    public static void bedrock(EntityMaid maid, BedrockModel<?> model, PoseStack stack, float partial) {
        if (!wants(maid)) return;
        var p = BoneHitRig.Profile.NATIVE;
        var parts = model.getModelMap();
        var slot = matching(maid, model, parts, p);
        if (slot == null)
            slot = bind(maid, model, parts, p, () -> BoneHitRig.nativeRig(parts).bindings(), BoneHitRig.nativeBones(parts));
        if (TailStepClient.active() && TailStepClient.planted(maid) != null && MaidAnimationData.isActive(maid, "tail_step_break")) {
            var selected = TailStepClient.selected(maid);
            for (var proxy : slot.pages[0]) {
                if (proxy.region() == HitRegion.TAIL && proxy.bone().equals(selected)) {
                    BedrockInteractionPose.orient(model, chainRoot(proxy).bone());
                    break;
                }
            }
        }
        slot.capture(maid, stack, partial);
        BedrockInteractionPose.pin(maid, model);
    }

    public static void gecko(EntityMaid maid, AnimatedGeoModel model, PoseStack stack, float partial) {
        if (model == null || !wants(maid)) return;
        var p = BoneHitRig.Profile.GECKO;
        var slot = matching(maid, model, model.geoModel(), p);
        if (slot == null)
            slot = bind(maid, model, model.geoModel(), p, () -> BoneHitRig.gecko(model).bindings(), BoneHitRig.geckoBones(model));
        slot.capture(maid, stack, partial);
    }

    /** 与绘制和物理共用已核对过的骨架版本，避免旧槽把同名新骨重新绑定到旧实例。 */
    public static void ysm(EntityMaid maid, Object model, Object revision, Map<String, Object> named,
                           PoseStack stack, float partial) {
        var profile = BoneHitRig.Profile.YSM;
        var slot = matching(maid, model, revision, profile);
        if (slot == null) {
            slot = bind(maid, model, revision, profile, () -> {
                try {
                    return BoneHitRig.ysm(maid, model, named, revision);
                } catch (Exception | LinkageError e) {
                    return new BoneHitRig.Binding[0];
                }
            }, BoneHitRig.ysmBones(named));
        }
        slot.capture(maid, stack, partial);
    }

    @Nullable
    public static Hit pick(Player player, float partial) {
        return pick(player, partial, CollisionReactionConfig.ACTIVE_DISTANCE.get());
    }

    @Nullable
    public static Hit pickTail(Player player, float partial) {
        return pick(player, partial, 3);
    }

    @Nullable
    private static Hit pick(Player player, float partial, double reach) {
        if (!player.isAlive() || player.isRemoved() || player.isSpectator() || !player.level().isClientSide)
            return null;
        Vec3 start = player.getEyePosition(partial), dir = player.getViewVector(partial).normalize(), end = start.add(dir.scale(reach));
        var level = player.level();
        var block = level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        double blockedAt = block.getType() == HitResult.Type.MISS ? Double.POSITIVE_INFINITY : start.distanceTo(block.getLocation());
        // 实体碰撞箱仅用于候选收集；其他女仆的空白碰撞箱同样不能挡住后面的可见部位。
        var candidates = level.getEntities(player, new AABB(start, end).inflate(EXTRA_ENVELOPE), e -> e.isPickable() && !e.isSpectator());
        EntityMaid winner = null;
        com.github.tartaricacid.touhoulittlemaid.entity.item.EntityChair seat = null;
        double seatAt = Double.POSITIVE_INFINITY;
        Proxy nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (var candidate : candidates) {
            if (!(candidate instanceof EntityMaid)) {
                AABB box = candidate.getBoundingBox();
                if (box.distanceToSqr(start) == 0) return null;
                var hit = box.clip(start, end);
                if (hit.isEmpty()) continue;
                double distance = start.distanceTo(hit.get());
                // 坐垫的选取盒高于实际垫面。只有垫上的乘客可命中重叠部分，后方实体仍被遮挡。
                if (candidate instanceof com.github.tartaricacid.touhoulittlemaid.entity.item.EntityChair chair
                        && chair.getFirstPassenger() instanceof EntityMaid && distance < seatAt) {
                    blockedAt = Math.min(blockedAt, seatAt);
                    seat = chair;
                    seatAt = distance;
                } else blockedAt = Math.min(blockedAt, distance);
            }
        }
        for (var candidate : candidates) {
            if (!(candidate instanceof EntityMaid maid)) continue;
            var slot = SLOTS.get(maid.getUUID());
            if (slot == null || !slot.current(maid)) continue;
            var sack = com.github.JumDa5he.moreanimation.sack.MaidSackState.of(maid);
            double ox = start.x - slot.origin.x, oy = start.y - slot.origin.y, oz = start.z - slot.origin.z;
            for (var proxy : slot.pages[slot.read]) {
                if (!proxy.path.visible || !slot.lastExtras && proxy.region().appendage()) continue;
                // 袋内手脚继续参与姿态求解，射线只使用胸腰代理和露出的头。
                if (sack.active() && (!com.github.JumDa5he.moreanimation.sack.SackConfig.EXTERNAL_IMPACT.get()
                        || proxy.region() != HitRegion.CHEST && proxy.region() != HitRegion.WAIST && !(sack.open() && proxy.region() == HitRegion.HEAD)))
                    continue;
                if (proxy.resolvedFrame != slot.sampledFrame && !proxy.bounds.nearRay(
                        proxy.path.matrix(slot.root), ox, oy, oz, dir, reach)) continue;
                if (!slot.resolve(proxy)) continue;
                double t = proxy.intersect(start, dir, reach);
                if (!Double.isFinite(t) || t >= blockedAt || t >= seatAt && maid.getVehicle() != seat) continue;
                if (t < best - TIE || Math.abs(t - best) <= TIE && (nearest == null || proxy.specificity() > nearest.specificity()
                        || proxy.specificity() == nearest.specificity() && (t < best || t == best && maid.getId() < winner.getId()))) {
                    best = t;
                    nearest = proxy;
                    winner = maid;
                }
            }
        }
        if (nearest == null) return null;
        Vec3 point = start.add(dir.scale(best));
        return new Hit(winner, nearest.region(), point, nearest.pivot(), nearest.local(point), best, nearest.tick,
                nearest.bone(), nearest.origin, nearest.shape(),
                nearest.materialLocal(point), nearest.zone(), nearest.chainId(), nearest.index());
    }

    /**
     * 合并同一骨骼上的代理区域，单段模型只计真实转轴至交点的距离。
     */
    public static Span span(Hit hit) {
        if (hit == null || !hit.region().loadBearing()) return Span.NONE;
        var slot = SLOTS.get(hit.maid().getUUID());
        if (slot == null || !slot.current(hit.maid())) return Span.NONE;
        var region = hit.region();
        if (!region.appendage() && !region.arm() && !region.leg()) {
            return new Span(hit.pivot().subtract(hit.snapshotOrigin()), (float) hit.pivot().distanceTo(hit.point()));
        }
        int last = region.appendage() ? hit.index() : region.segment();
        Vec3 point = hit.point();
        double length = 0;
        for (int i = last; i >= 0; i--) {
            for (var p : slot.pages[slot.read]) {
                var r = p.region();
                if (region.appendage() ? r != region || p.chainId() != hit.chainId() || p.index() != i
                        : r.support() != region.support() || r.left() != region.left() || r.segment() != i)
                    continue;
                if (!slot.resolve(p) || p.snapshot() != hit.snapshot()) continue;
                Vec3 joint = p.origin.add(p.bx, p.by, p.bz);
                if (region.ear() && i == 0 && p.count() == 1) {
                    Proxy root = find(hit.maid(), region, hit.bone(), 0);
                    if (root != null) joint = root.world(0, -1, 0);
                }
                length += point.distanceTo(joint);
                point = joint;
                break;
            }
        }
        return new Span(point.subtract(hit.snapshotOrigin()), (float) length);
    }

    /**
     * 锁定骨上的材质点采用骨自身枢轴；头颈和脚踝的受力支点仍供单次推拉使用。
     */
    @Nullable
    public static Vec3 anchor(EntityMaid maid, HitRegion region, String bone, Vec3 local) {
        Proxy proxy = find(maid, region, bone, -1);
        return proxy == null ? null : proxy.materialPoint(local);
    }

    /**
     * 界面只标记本帧确实绘制的抓点，不能把上一帧的位置画在视锥或遮挡物外。
     */
    @Nullable
    static Vec3 visibleAnchor(EntityMaid maid, HitRegion region, String bone, Vec3 local) {
        Slot slot = SLOTS.get(maid.getUUID());
        return slot != null && slot.lastFrame == EffectRenderContext.frame() ? anchor(maid, region, bone, local) : null;
    }

    /**
     * 主体绘制已结束，阴影只能读取同一帧最终实际采用的位移。
     */
    public static Vec3 shadowOffset(EntityMaid maid) {
        if (!EffectRenderContext.mainEntity(maid)) return Vec3.ZERO;
        Slot slot = SLOTS.get(maid.getUUID());
        return slot != null && slot.lastFrame == EffectRenderContext.frame() && slot.entityId == maid.getId() ? slot.preview : Vec3.ZERO;
    }

    @Nullable
    public static Vec3 anchorOffset(EntityMaid maid, HitRegion region, String bone, Vec3 local) {
        Proxy proxy = find(maid, region, bone, -1);
        // 本地第一人称提前量绝不送回服务端，否则下一次跟随会把同一段移动计算两遍。
        return proxy == null ? null : proxy.materialPoint(local).subtract(proxy.origin).subtract(SLOTS.get(maid.getUUID()).preview);
    }

    @Nullable
    static Proxy find(EntityMaid maid, HitRegion region, String bone, int zone) {
        Slot slot = SLOTS.get(maid.getUUID());
        if (slot == null || !slot.current(maid)) return null;
        for (var proxy : slot.pages[slot.read]) {
            if (proxy.region() != region || !proxy.bone().equals(bone)) continue;
            if ((zone < 0 || !region.appendage() || proxy.zone() == zone) && slot.resolve(proxy)) return proxy;
        }
        return null;
    }

    @Nullable
    static AppendagePart part(EntityMaid maid, HitRegion region, String bone, int zone) {
        Proxy proxy = find(maid, region, bone, zone);
        return proxy == null ? null : proxy.binding.part();
    }

    /**
     * 使用耳根段的下端作为局部转轴，兼容原枢轴位于耳廓中央的单骨耳。
     */
    static void earBase(EntityMaid maid, HitRegion region, String bone, org.joml.Vector3f out) {
        out.zero();
        Proxy root = find(maid, region, bone, 0);
        if (root == null || root.count() != 1) return;
        var m = root.binding.unitToBone();
        out.set(m.m30() - m.m10(), m.m31() - m.m11(), m.m32() - m.m12());
        if (!out.isFinite() || out.lengthSquared() > .09f) out.zero();
    }

    @Nullable
    public static Vec3 headPivotOffset(EntityMaid maid) {
        Slot slot = SLOTS.get(maid.getUUID());
        if (slot == null || slot.head < 0 || !slot.current(maid)) return null;
        var head = slot.pages[slot.read][slot.head];
        return slot.resolve(head) ? head.pivotOffset() : null;
    }

    /** 酒狐第三节处于压扁段的外侧，第四节开始恢复厚度。短尾取中段，九尾始终沿命中的尾链定位。 */
    @Nullable private static Proxy stepProxy(Slot slot, String bone) {
        if (!slot.lastExtras) return null;
        var proxies = slot.pages[slot.read];
        Proxy chosen = null;
        for (var p : proxies) {
            if (p.region() == HitRegion.TAIL && p.bone().equals(bone)) { chosen = p; break; }
        }
        if (chosen == null) return null;
        for (var p : proxies) {
            if (p.region() != HitRegion.TAIL || p.chainId() != chosen.chainId()) continue;
            if (p.count() == 1 ? p.zone() == 1 : p.index() == Math.min(2, p.count() / 2)) { chosen = p; break; }
        }
        return slot.resolve(chosen) ? chosen : null;
    }

    @Nullable public static Vec3 stepPoint(EntityMaid maid, String bone) {
        Slot slot = SLOTS.get(maid.getUUID());
        if (slot == null || !slot.current(maid)) return null;
        var p = stepProxy(slot, bone);
        if (p == null) return null;
        var surface = p.center().add(0, pressHeight(p), 0);
        return new Vec3(surface.x, Math.max(maid.getY() + .015, surface.y), surface.z);
    }

    private static double pressHeight(Proxy chosen) {
        var m = chosen.world;
        return Math.sqrt(m.m01() * m.m01() + m.m21() * m.m21()) * .82;
    }

    private static Proxy chainRoot(Proxy p) {
        while (p.predecessor != null) p = p.predecessor;
        return p;
    }

    @FunctionalInterface
    public interface Adjust<E extends Exception> {
        boolean move(String name, org.joml.Vector3f delta) throws E;
    }

    /** 只在刚写入的快照上校正压痕，尾根与尾尖的转角仍由动画驱动。 */
    public static <E extends Exception> void pin(EntityMaid maid, Object model, Adjust<E> adjust) throws E {
        Vec3 foot = TailStepClient.planted(maid);
        if (foot == null) return;
        var slot = SLOTS.get(maid.getUUID());
        if (slot == null || slot.model != model || slot.sampledFrame != EffectRenderContext.frame() || !slot.current(maid)) return;
        var p = stepProxy(slot, TailStepClient.selected(maid));
        if (p == null) return;
        // 只在选择落点时限制最低高度。压痕低于地面时必须从真实表面算回差，否则会逐帧少补一截。
        double radius = pressHeight(p);
        var difference = foot.subtract(p.center().add(0, radius, 0));
        boolean turning = MaidAnimationData.isActive(maid, "tail_step_break");
        // 转身由首节整体平移。其他阶段只在同一尾链的直接父子间分摊，单骨的各拾取分区不重复移动。
        Proxy target = turning ? chainRoot(p) : p;
        int linked = 1;
        for (var node = target; linked < TailPin.MAX_SEGMENTS && node.predecessor != null
                && node.path.parent == node.predecessor.path; node = node.predecessor) linked++;
        if (slot.pin == null) slot.pin = new TailPin();
        int count = slot.pin.plan(target.path, slot.root, difference, radius, linked, turning);
        if (count == 0) return;
        Proxy end = null;
        for (int i = 0; i < count; i++) {
            if (!adjust.move(target.bone(), slot.pin.offset(i))) break;
            end = target;
            target = target.predecessor;
        }
        if (end == null) return;
        // 仅刷新本轮写过的父级和压痕，其他尾链不参与矩阵重算。
        for (Proxy node = p; node != null; node = node.predecessor) {
            node.path.capture();
            node.resolvedFrame = Long.MIN_VALUE;
            if (node == end) break;
        }
    }

    public static List<Proxy> proxies(EntityMaid maid) {
        Slot slot = SLOTS.get(maid.getUUID());
        if (slot == null || !slot.current(maid)) return List.of();
        List<Proxy> result = new ArrayList<>(slot.bindings.length);
        for (var proxy : slot.pages[slot.read]) if (slot.resolve(proxy)) result.add(proxy);
        return List.copyOf(result);
    }

    public static void forEachNearby(Player player, Consumer<Proxy> consumer) {
        double range = CollisionReactionConfig.ACTIVE_DISTANCE.get() + EXTRA_ENVELOPE + 2;
        for (var slot : SLOTS.values()) {
            if (!(player.level().getEntity(slot.entityId) instanceof EntityMaid maid) || !maid.getUUID().equals(slot.id)
                    || !slot.current(maid) || player.distanceToSqr(maid) > range * range) continue;
            for (var proxy : slot.pages[slot.read]) if (slot.resolve(proxy)) consumer.accept(proxy);
        }
    }

    @SubscribeEvent
    public static void stage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            if (EffectRenderContext.shadowPass()) return;
            var push = com.github.JumDa5he.moreanimation.client.ClientKeyMappings.ACTIVE_PUSH;
            var pull = com.github.JumDa5he.moreanimation.client.ClientKeyMappings.ACTIVE_PULL;
            inspectEveryFrame = BoneHitDebug.enabled() || push.getKeyModifier().isActive(push.getKeyConflictContext())
                    || pull.getKeyModifier().isActive(pull.getKeyConflictContext());
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid)
            SLOTS.remove(maid.getUUID());
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel) {
            SLOTS.clear();
            YsmHitHierarchy.clear();
            SackYsmMask.clear();
            com.github.JumDa5he.moreanimation.sack.client.SackHeadProfile.clear();
        }
    }

    @EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
    public static final class Reload {
        @SubscribeEvent
        public static void register(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) manager -> Minecraft.getInstance().execute(() -> {
                SLOTS.clear();
                YsmHitHierarchy.clear();
                SackYsmMask.clear();
                com.github.JumDa5he.moreanimation.sack.client.SackHeadProfile.clear();
            }));
        }
    }
}
