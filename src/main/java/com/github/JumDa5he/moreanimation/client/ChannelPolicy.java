package com.github.JumDa5he.moreanimation.client;

/**
 * 输入是旋转、位置和缩放的位集。只裁剪发生冲突且当前队列实际写入的通道。
 */
public final class ChannelPolicy {
    public enum Role {OTHER, BODY, FACE, BASE}

    /** 身体关键帧优先。过滤过渡队列自动补入的值，防止基础层未冲突的通道也被清空。 */
    public static int keyed(Role role, int written, int protectedPose, int body, int expression, int excluded) {
        if (role == Role.BODY) return written & (excluded | ~body);
        if (role == Role.FACE) excluded |= ~expression;
        return blocked(role, written, protectedPose, body, expression, excluded);
    }

    public static int blocked(Role role, int written, int protectedPose, int body, int expression, int excluded) {
        int mask = excluded;
        if (role != Role.BODY) mask |= protectedPose | body;
        if (role != Role.FACE) mask |= expression & ~protectedPose;
        return written & mask;
    }

    private ChannelPolicy() {
    }
}
