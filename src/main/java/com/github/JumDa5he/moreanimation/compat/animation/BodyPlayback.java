package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.compat.network.AnimationSyncPacket;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 两个逻辑端按实体实例分开保存。兼容标签是服务端镜像，读档时不会拿它重建已失效的会话。
 */
public final class BodyPlayback {
    public enum Origin {EVENT, MANUAL, CONTINUOUS, SESSION, FACE_FEEDBACK, DEATH}

    public record Frame(String action, long start, int duration, int priority, boolean lock, Origin origin,
                        UUID session) {
        public long end() {
            return start + duration;
        }

        boolean live(long now) {
            return now < end();
        }
    }

    private static final Map<EntityMaid, Frame> SERVER = new WeakHashMap<>();
    private static final Map<EntityMaid, Frame> CLIENT = new WeakHashMap<>();
    private static final String ACTION = "moreanimation_active_action";
    private static final String START = "moreanimation_active_start";
    private static final String UNTIL = "moreanimation_active_until";
    private static final String PRIORITY = "moreanimation_active_priority";
    private static final String LOCK = "moreanimation_active_lock_movement";

    private BodyPlayback() {
    }

    private static Map<EntityMaid, Frame> side(EntityMaid maid) {
        return maid.level().isClientSide ? CLIENT : SERVER;
    }

    public static Frame current(EntityMaid maid) {
        Frame frame = side(maid).get(maid);
        return frame != null && frame.live(maid.level().getGameTime()) ? frame : null;
    }

    static boolean present(EntityMaid maid) {
        return side(maid).containsKey(maid);
    }

    static void install(EntityMaid maid, Frame frame) {
        side(maid).put(maid, frame);
        if (maid.level().isClientSide) return;
        var tag = maid.getPersistentData();
        tag.putString(ACTION, frame.action());
        tag.putLong(START, frame.start());
        tag.putLong(UNTIL, frame.end());
        tag.putInt(PRIORITY, frame.priority());
        tag.putBoolean(LOCK, frame.lock());
    }

    public static void clear(EntityMaid maid) {
        side(maid).remove(maid);
        if (maid.level().isClientSide) return;
        var tag = maid.getPersistentData();
        tag.remove(ACTION);
        tag.remove(START);
        tag.remove(UNTIL);
        tag.remove(PRIORITY);
        tag.remove(LOCK);
        tag.remove("moreanimation_legacy_managed_action");
        tag.remove("moreanimation_legacy_managed_start");
    }

    static void forget(EntityMaid maid) {
        side(maid).remove(maid);
    }

    /**
     * 拉耳、摸头和弹额头松手后只播完剩余片段，归还玩家输入。
     */
    public static void finishTap(EntityMaid maid, UUID token, int duration) {
        Frame current = current(maid);
        if (current == null || !token.equals(current.session()) || !(current.action().startsWith("ear_pull_")
                || "pet_reaction".equals(current.action())
                || ActionCatalog.has(current.action(), ActionCatalog.Trait.FLICK_REACTION))) return;
        continueAsEvent(maid, current, duration);
    }

    /**
     * 连击已满足收尾条件时，把最后一掌的剩余时间交给反馈流程。
     */
    public static void finishSlap(EntityMaid maid, UUID token) {
        Frame current = current(maid);
        if (current == null || !token.equals(current.session())) return;
        if ("slapleft".equals(current.action()) || "slapright".equals(current.action())) {
            continueAsEvent(maid, current, current.duration());
        }
    }

    private static void continueAsEvent(EntityMaid maid, Frame current, int duration) {
        install(maid, new Frame(current.action(), current.start(), duration, current.priority(), current.lock(), Origin.EVENT, null));
        publish(maid);
    }

    static void release(UUID token, EntityMaid maid) {
        Frame frame = side(maid).get(maid);
        if (frame == null || !token.equals(frame.session())) return;
        if (maid.level().isClientSide) clear(maid);
        else MaidAnimationData.stop(maid);
    }

    static void publish(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel)) return;
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid), new AnimationSyncPacket(maid));
    }

    public static void receive(EntityMaid maid, Frame frame) {
        if (!maid.level().isClientSide || frame.duration() <= 0 || !frame.live(maid.level().getGameTime())) return;
        Frame previous = current(maid);
        if (previous != null && previous.start() > frame.start()) return;
        if (frame.equals(previous)) return;
        install(maid, frame);
        if (frame.origin() == Origin.DEATH) {
            DeathPresentation.begin(maid, (int) Math.min(frame.duration(), frame.end() - maid.level().getGameTime()));
        }
    }
}
