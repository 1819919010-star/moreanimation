package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.LeanLookGaze;
import com.github.JumDa5he.moreanimation.compat.event.LeanLookEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.Minecraft;
import org.apache.logging.log4j.LogManager;

import java.util.IdentityHashMap;
import java.util.Map;

public final class YsmLeanGaze {
    private record Saved(Object data, YsmAccess.Gaze angles, float yaw, float pitch) {
    }

    private static final Map<Object, Saved> SAVED = new IdentityHashMap<>();
    private static YsmAccess.Gaze angles;
    private static boolean reported;

    private YsmLeanGaze() {
    }

    public static void apply(Object actual, Object animatable, Object data) {
        if (!(actual instanceof EntityMaid maid) || !LeanLookEvent.isPlaying(maid) || data == null) return;
        restore(animatable);
        try {
            if (angles == null || !angles.yaw().getDeclaringClass().isInstance(data))
                angles = YsmAccess.gaze(data.getClass());
            float yaw = angles.yaw().getFloat(data), pitch = angles.pitch().getFloat(data);
            float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
            var corrected = LeanLookGaze.correct(maid, yaw, pitch, partial);
            if (corrected == null) return;
            SAVED.put(animatable, new Saved(data, angles, yaw, pitch));
            angles.yaw().setFloat(data, corrected.x);
            angles.pitch().setFloat(data, corrected.y);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            restore(animatable);
            warn(error);
        }
    }

    public static void restore(Object animatable) {
        var saved = SAVED.remove(animatable);
        if (saved == null) return;
        try {
            try {
                saved.angles.yaw().setFloat(saved.data, saved.yaw);
            } finally {
                saved.angles.pitch().setFloat(saved.data, saved.pitch);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            warn(error);
        }
    }

    static void endFrame() {
        if (!SAVED.isEmpty()) for (Object key : SAVED.keySet().toArray()) restore(key);
    }

    static void clear() {
        endFrame();
        angles = null;
        reported = false;
    }

    private static void warn(Throwable error) {
        if (!reported) LogManager.getLogger().warn("当前 YSM 的视线修正不可用，保留其他附加姿态", error);
        reported = true;
    }
}
