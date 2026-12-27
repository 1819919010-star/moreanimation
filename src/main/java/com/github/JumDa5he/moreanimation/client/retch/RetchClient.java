package com.github.JumDa5he.moreanimation.client.retch;

import com.github.JumDa5he.moreanimation.client.GeckoForm;
import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmRetchAnchors;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 同步动作只提供播放实例；最终嘴部位置在本机采样，脱离嘴巴后只沿世界重力运动。
 */
@Mod.EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class RetchClient {
    static final Map<UUID, Emitter> STATES = new HashMap<>();
    static final Drop[] DROPS = new Drop[RetchTuning.MAX_DROPS];
    private static WeakReference<ClientLevel> world = new WeakReference<>(null);
    private static long lastProcessedTick = Long.MIN_VALUE;
    private static int nextSlot;
    private static long totalEmitted;

    static {
        for (int i = 0; i < DROPS.length; i++) DROPS[i] = new Drop();
    }

    static final class Emitter {
        final UUID uuid;
        final int entityId, form, appearance;
        final Object runtime, revision, texture;
        final long start;
        Vec3 mouth = Vec3.ZERO, mouthSide = Vec3.ZERO, entityPosition = Vec3.ZERO;
        final float[] laneLengths = new float[RetchTuning.STREAM_COUNT];
        long capturedTick, frame = -1, drawn = -1, nextDrop;
        float opening, freeLength;
        int light;
        boolean valid;

        Emitter(EntityMaid maid, Object runtime, Object revision, Object texture, long nextDrop) {
            uuid = maid.getUUID();
            entityId = maid.getId();
            form = MaidAnimationData.formMode(maid);
            appearance = ActivePushPullTarget.localModelStamp(maid);
            this.runtime = runtime;
            this.revision = revision;
            this.texture = texture;
            start = MaidAnimationData.activeStart(maid);
            this.nextDrop = nextDrop;
        }

        boolean sameSubject(EntityMaid maid) {
            return entityId == maid.getId() && uuid.equals(maid.getUUID()) && form == MaidAnimationData.formMode(maid);
        }

        boolean sameGeometry(Object runtime, Object revision, Object texture) {
            return this.runtime == runtime && this.revision == revision && Objects.equals(this.texture, texture);
        }

        boolean playing(EntityMaid maid) {
            return MaidAnimationData.isActive(maid, "retch") && MaidAnimationData.activeStart(maid) == start;
        }
    }

    /**
     * 每个原槽位保存一批五色液滴，共用重力和寿命，不增加五倍粒子对象。
     */
    static final class Drop {
        Emitter owner;
        boolean active;
        double x, y, z, prevX, prevY, prevZ, velocityY;
        double sideX, sideY, sideZ;
        float width, length;
        int age, light, lanes;

        RetchDropParticle particle;

        void remove() {
            active = false;
            owner = null;
            if (particle != null) particle.remove();
            particle = null;
        }
    }

    private RetchClient() {
    }

    public static void clear() {
        STATES.clear();
        for (Drop drop : DROPS) drop.remove();
        world.clear();
        lastProcessedTick = Long.MIN_VALUE;
        nextSlot = 0;
        GeckoRetchAnchors.clear();
        YsmRetchAnchors.clear();
    }

    private static ClientLevel checkWorld() {
        ClientLevel level = Minecraft.getInstance().level;
        if (world.get() != level) {
            clear();
            world = new WeakReference<>(level);
        }
        return level;
    }

    public static boolean accepts(EntityMaid maid, MultiBufferSource buffers) {
        var mc = Minecraft.getInstance();
        return maid.level() == mc.level
                && maid.isAlive() && !maid.isRemoved() && !maid.isInvisible() && !GeckoForm.foxVisible(maid)
                && MaidAnimationData.isActive(maid, "retch") && EffectRenderContext.accepts(maid, buffers)
                && mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(maid.position()) <= RetchTuning.VIEW_DISTANCE_SQUARED;
    }

    public static void capture(EntityMaid maid, String backend, Object runtime, Object revision, Object texture,
                               Vec3 mouthWorld, Vec3 mouthSide, float opening, int light) {
        if (maid.level() != world.get() || maid.isYsmModel() != backend.equals("ysm")
                || !MaidAnimationData.isActive(maid, "retch")) return;
        if (mouthWorld == null || !Double.isFinite(mouthWorld.x + mouthWorld.y + mouthWorld.z)
                || mouthWorld.distanceToSqr(maid.position()) > 25 || !Float.isFinite(opening)
                || mouthSide == null || !Double.isFinite(mouthSide.lengthSqr()) || mouthSide.lengthSqr() < .99) {
            invalidate(maid, backend);
            return;
        }
        long now = maid.level().getGameTime();
        Emitter state = STATES.get(maid.getUUID());
        if (state != null && !state.sameSubject(maid)) {
            forget(maid.getUUID());
            state = null;
        }
        // 换装只重建口沿。已经离开嘴部的液滴按世界坐标继续下落，不依赖旧皮肤。
        if (state == null || state.start != MaidAnimationData.activeStart(maid)
                || state.appearance != ActivePushPullTarget.localModelStamp(maid) || !state.sameGeometry(runtime, revision, texture)) {
            if (state == null && STATES.size() >= RetchTuning.MAX_EMITTERS) return;
            long next = state != null && state.playing(maid) ? state.nextDrop : now;
            state = new Emitter(maid, runtime, revision, texture, next);
            STATES.put(maid.getUUID(), state);
        }
        long frame = EffectRenderContext.frame();
        if (state.frame == frame) return;
        state.frame = frame;
        state.capturedTick = now;
        state.mouth = mouthWorld;
        state.mouthSide = mouthSide;
        state.entityPosition = maid.position();
        state.opening = Math.max(0, Math.min(1, opening));
        state.light = light;
        state.valid = true;
    }

    public static void invalidate(EntityMaid maid, String backend) {
        if (maid.isYsmModel() != backend.equals("ysm")) return;
        Emitter state = STATES.get(maid.getUUID());
        if (state != null) {
            state.valid = false;
            state.freeLength = 0;
        }
    }

    private static void forget(UUID uuid) {
        STATES.remove(uuid);
        for (Drop drop : DROPS) if (drop.active && drop.owner.uuid.equals(uuid)) drop.remove();
    }

    private static EntityMaid resolve(ClientLevel level, Emitter owner) {
        if (!(level.getEntity(owner.entityId) instanceof EntityMaid maid) || !maid.isAlive() || maid.isRemoved()
                || !owner.sameSubject(maid)) return null;
        return maid;
    }

    static boolean fresh(Emitter state, long now) {
        return state.valid && now >= state.capturedTick && now - state.capturedTick <= RetchTuning.SNAPSHOT_MAX_AGE;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ClientLevel level = checkWorld();
        if (level == null || Minecraft.getInstance().isPaused()) return;
        long now = level.getGameTime();
        if (now == lastProcessedTick) return;
        if (now < lastProcessedTick) {
            clear();
            world = new WeakReference<>(level);
        }
        lastProcessedTick = now;
        moveDrops(level);
        Iterator<Emitter> iterator = STATES.values().iterator();
        while (iterator.hasNext()) {
            Emitter state = iterator.next();
            EntityMaid maid = resolve(level, state);
            if (maid == null) {
                iterator.remove();
                for (Drop drop : DROPS) if (drop.active && drop.owner.uuid.equals(state.uuid)) drop.remove();
                continue;
            }
            if (!state.playing(maid) || state.appearance != ActivePushPullTarget.localModelStamp(maid)) {
                iterator.remove();
                continue;
            }
            float strength = RetchTuning.strength(now - state.start, state.opening);
            if (!fresh(state, now) || strength <= 0 || maid.isInvisible()
                    || state.entityPosition.distanceToSqr(maid.position()) > RetchTuning.MAX_ENTITY_DISPLACEMENT_SQUARED) {
                state.nextDrop = now + RetchTuning.interval(strength);
                state.freeLength = 0;
                // 离屏不保留越来越多的发射器；重新可见时重新取得本次动作的新鲜快照。
                if (now - state.capturedTick > 10) iterator.remove();
                continue;
            }
            state.freeLength = clearLength(level, maid, state.mouth, RetchTuning.streamLength(strength));
            updateLaneLengths(level, maid, state, RetchTuning.streamLength(strength));
            if (now < state.nextDrop) continue;
            state.nextDrop = now + RetchTuning.interval(strength);
            if (state.freeLength >= .025f) emit(state, strength);
        }
    }

    private static float clearLength(ClientLevel level, EntityMaid maid, Vec3 mouth, float length) {
        Vec3 end = mouth.add(0, -length, 0);
        if (!level.hasChunkAt(BlockPos.containing(end))) return 0;
        var hit = level.clip(new ClipContext(mouth, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, maid));
        return hit.getType() == HitResult.Type.MISS ? length : (float) Math.max(0, mouth.y - hit.getLocation().y - .006);
    }

    private static AABB batchBounds(Vec3 from, Vec3 to, double sx, double sy, double sz, float halfWidth) {
        double reach = RetchTuning.CENTER_STREAM * RetchTuning.STREAM_SPACING;
        return new AABB(from, to).inflate(Math.abs(sx) * reach + halfWidth,
                Math.abs(sy) * reach + halfWidth, Math.abs(sz) * reach + halfWidth);
    }

    private static void updateLaneLengths(ClientLevel level, EntityMaid maid, Emitter state, float length) {
        Vec3 side = state.mouthSide;
        // 空气中只检查一次整排范围；临近方块时才分别裁剪侧边短流，中央仍沿用原结果。
        boolean nearbyBlock = level.getBlockCollisions(maid, batchBounds(state.mouth, state.mouth.add(0, -length, 0),
                side.x, side.y, side.z, RetchTuning.STREAM_WIDTH / 2)).iterator().hasNext();
        for (int lane = 0; lane < RetchTuning.STREAM_COUNT; lane++) {
            state.laneLengths[lane] = lane == RetchTuning.CENTER_STREAM ? state.freeLength
                    : nearbyBlock ? clearLength(level, maid, state.mouth.add(side.scale(RetchTuning.laneOffset(lane))), length) : length;
        }
    }

    private static void emit(Emitter state, float strength) {
        int ownCount = 0;
        for (Drop drop : DROPS) if (drop.active && drop.owner.uuid.equals(state.uuid)) ownCount++;
        if (ownCount >= RetchTuning.MAX_DROPS_PER_MAID) return;
        for (int i = 0; i < DROPS.length; i++) {
            Drop drop = DROPS[nextSlot];
            nextSlot = (nextSlot + 1) % DROPS.length;
            if (drop.active) continue;
            drop.owner = state;
            drop.active = true;
            drop.age = 0;
            drop.light = state.light;
            drop.x = drop.prevX = state.mouth.x;
            drop.z = drop.prevZ = state.mouth.z;
            drop.y = drop.prevY = state.mouth.y - state.freeLength;
            // 横向排列在出生时冻结，后续转头只影响新的批次。
            drop.sideX = state.mouthSide.x;
            drop.sideY = state.mouthSide.y;
            drop.sideZ = state.mouthSide.z;
            drop.lanes = 0;
            for (int lane = 0; lane < RetchTuning.STREAM_COUNT; lane++)
                if (state.laneLengths[lane] >= state.freeLength - .001f) drop.lanes |= 1 << lane;
            // 此处唯一的速度分量是世界 Y，不乘头部矩阵、不继承实体移动速度。
            drop.velocityY = -RetchTuning.INITIAL_DOWN_SPEED;
            drop.width = RetchTuning.DROP_WIDTH * (.7f + .3f * strength);
            drop.length = RetchTuning.DROP_LENGTH * (.8f + .2f * strength);
            drop.particle = new RetchDropParticle(Minecraft.getInstance().level, drop);
            Minecraft.getInstance().particleEngine.add(drop.particle);
            totalEmitted++;
            return;
        }
    }

    private static void moveDrops(ClientLevel level) {
        for (Drop drop : DROPS) {
            if (!drop.active) continue;
            EntityMaid maid = resolve(level, drop.owner);
            if (maid == null || ++drop.age >= RetchTuning.LIFETIME) {
                drop.remove();
                continue;
            }
            drop.prevX = drop.x;
            drop.prevY = drop.y;
            drop.prevZ = drop.z;
            drop.velocityY = Math.max(-RetchTuning.MAX_DOWN_SPEED, drop.velocityY - RetchTuning.GRAVITY);
            double nextY = drop.y + drop.velocityY;
            Vec3 from = new Vec3(drop.x, drop.y, drop.z), to = new Vec3(drop.x, nextY - drop.length / 2, drop.z);
            int center = 1 << RetchTuning.CENTER_STREAM;
            if ((drop.lanes & center) != 0 && hitsBlock(level, maid, from, to)) drop.lanes &= ~center;
            // 大部分下落轨迹在空气中，共用范围快检，不无条件做五次方块射线。
            if ((drop.lanes & ~center) != 0) {
                AABB bounds = batchBounds(from, to, drop.sideX, drop.sideY, drop.sideZ, drop.width / 2);
                boolean nearbyBlock = level.getBlockCollisions(maid, bounds).iterator().hasNext();
                if (nearbyBlock || bounds.minY < level.getMinBuildHeight() || !level.hasChunksAt(
                        BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                        BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) {
                    for (int lane = 0; lane < RetchTuning.STREAM_COUNT; lane++) {
                        if (lane == RetchTuning.CENTER_STREAM || (drop.lanes & 1 << lane) == 0) continue;
                        float offset = RetchTuning.laneOffset(lane);
                        Vec3 end = to.add(drop.sideX * offset, drop.sideY * offset, drop.sideZ * offset);
                        if (hitsBlock(level, maid, from.add(drop.sideX * offset, drop.sideY * offset, drop.sideZ * offset), end))
                            drop.lanes &= ~(1 << lane);
                    }
                }
            }
            if (drop.lanes == 0) {
                drop.remove();
                continue;
            }
            drop.y = nextY;
            if (drop.particle != null) drop.particle.setPos(drop.x, drop.y, drop.z);
        }
    }

    private static boolean hitsBlock(ClientLevel level, EntityMaid maid, Vec3 from, Vec3 to) {
        return to.y < level.getMinBuildHeight() || !level.hasChunkAt(BlockPos.containing(to))
                || level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, maid)).getType() != HitResult.Type.MISS;
    }

    public static void drawAttached(EntityMaid maid, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        Emitter state = STATES.get(maid.getUUID());
        if (state == null || state.frame != EffectRenderContext.frame() || state.drawn == state.frame
                || !state.valid || state.freeLength <= 0 || !state.playing(maid)) return;
        state.drawn = state.frame;
        RetchRenderer.drawAttached(state, partial, buffers, maid.level().getGameTime());
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) forget(maid.getUUID());
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }
}
