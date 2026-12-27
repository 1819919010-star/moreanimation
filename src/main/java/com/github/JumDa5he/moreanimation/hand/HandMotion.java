package com.github.JumDa5he.moreanimation.hand;

import java.util.List;

/** 按传输顺序追加动作。轮盘和推倒后的随机手势分开维护。 */
public enum HandMotion {
    IDLE(""),
    FLICK("finger_flick"),
    PAT("head_pat"),
    LEFT("slap_left"),
    BACK("slap_back"),
    OK("ok"),
    MIDDLE("middle_finger"),
    UP("thumbs_up"),
    DOWN("thumbs_down"),
    POINT("point_up", 60, 75),
    PALM("palm_push", 87, 125),
    FINGER_HEART("finger_heart", 78, 86),
    HEART("heart_hands"),
    LINK("two_fingers_up_down");

    public static final List<HandMotion> PUSH_GESTURES = List.of(OK, UP, MIDDLE, DOWN, FINGER_HEART);
    public static final List<HandMotion> GESTURES = List.of(OK, UP, MIDDLE, DOWN, FINGER_HEART, POINT, PALM, HEART, LINK);
    public final String clip;
    public final int duration;
    public final float preview;

    HandMotion(String clip) {
        this(clip, 0, 0);
    }

    HandMotion(String clip, int ticks, int previewFrame) {
        this.clip = clip;
        this.duration = ticks;
        this.preview = previewFrame / 60f;
    }

    public boolean slap() {
        return this == LEFT || this == BACK;
    }

    public boolean paired() {
        return this == HEART || this == LINK;
    }

    public boolean selectable() {
        return this == IDLE || GESTURES.contains(this);
    }

    /** 左手模型的挥掌轨迹也已镜像，交换两个片段才能保持鼠标的挥动方向。 */
    public HandMotion forSide(boolean left) {
        if (!left || !slap()) return this;
        return this == LEFT ? BACK : LEFT;
    }
}
