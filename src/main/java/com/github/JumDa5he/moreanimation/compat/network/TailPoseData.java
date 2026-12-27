package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.compat.animation.TailSpringMath;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 常规拖动只发目标角。闻尾开始时额外保存各节的真实冻结姿态，让后来进入视野的玩家也能看见。
 */
public record TailPoseData(String tail, boolean grabbed, boolean frozen, float yaw, float pitch,
                           List<Integer> segments) {
    private static final float SCALE = 10000;
    private static final int COUNT = TailSpringMath.SEGMENTS;
    public static final TailPoseData EMPTY = new TailPoseData("", false, false, 0, 0);

    public TailPoseData {
        if (!frozen) segments = List.of();
        else if (segments.size() != COUNT) segments = Collections.nCopies(COUNT, 0);
        else segments = List.copyOf(segments);
    }

    public TailPoseData(String tail, boolean grabbed, boolean frozen, float yaw, float pitch) {
        this(tail, grabbed, frozen, yaw, pitch, List.of());
    }

    public TailPoseData(FriendlyByteBuf buf) {
        this(buf.readUtf(128), buf.readBoolean(), buf.readBoolean(), buf);
    }

    private TailPoseData(String tail, boolean grabbed, boolean frozen, FriendlyByteBuf buf) {
        this(tail, grabbed, frozen, buf.readShort() / SCALE, buf.readShort() / SCALE, readPose(buf, frozen));
    }

    private static List<Integer> readPose(FriendlyByteBuf buf, boolean frozen) {
        if (!frozen) return List.of();
        var result = new ArrayList<Integer>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            result.add(pack(buf.readShort() / SCALE, buf.readShort() / SCALE, i));
        }
        return result;
    }

    public static TailPoseData freeze(String tail, float yaw, float pitch, float[] currentYaw, float[] currentPitch) {
        var result = new ArrayList<Integer>(COUNT);
        for (int i = 0; i < COUNT; i++) result.add(pack(currentYaw[i], currentPitch[i], i));
        return new TailPoseData(tail, false, true, yaw, pitch, result);
    }

    private static int pack(float yaw, float pitch, int index) {
        float limit = TailSpringMath.segmentLimit(index);
        int x = Math.round(Math.max(-limit, Math.min(limit, yaw)) * SCALE);
        int y = Math.round(Math.max(-limit, Math.min(limit, pitch)) * SCALE);
        return (x << 16) | (y & 0xffff);
    }

    public void applyFrozen(float[] yaw, float[] pitch) {
        if (!frozen) return;
        for (int i = 0; i < COUNT; i++) {
            int pair = segments.get(i);
            yaw[i] = (pair >> 16) / SCALE;
            pitch[i] = (short) pair / SCALE;
        }
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(tail, 128);
        buf.writeBoolean(grabbed);
        buf.writeBoolean(frozen);
        buf.writeShort(Math.round(yaw * SCALE));
        buf.writeShort(Math.round(pitch * SCALE));
        if (frozen) segments.forEach(buf::writeInt);
    }
}
