package com.github.JumDa5he.moreanimation.collision;

/** 左右对称的区域共用参数。带符号的头部份额表示相对躯干的惯性。 */
public enum LocalImpactProfile {
    HEAD(1, 1, .15, .78, .025, .045),
    CHEST(1, 1, .72, -.12, .085, .075),
    WAIST(1, 1, .18, -.09, .67, .06),
    EAR(.84, .84, .24, .86, .04, .03),
    TAIL(.95, .95, .47, -.09, .78, .08),
    UPPER_ARM(.80, .80, .14, -.02, .03, .01, new Chain(.49, .21, .10, 1.65, .76, .48, 30, 390)),
    FOREARM(.70, .70, .07, -.01, .015, .005, new Chain(.57, .22, .11, 1.85, .77, .58, 36, 460)),
    HAND(.65, .65, .045, -.005, .01, 0, new Chain(.66, .19, .09, 2.05, .78, .68, 38, 480)),
    THIGH(.85, .85, .10, -.015, .18, .005, new Chain(.48, .16, .06, 1.50, .80, .48, 34, 400)),
    SHIN(.65, .65, .055, -.005, .11, .01, new Chain(.55, .20, .07, 1.70, .79, .55, 36, 440)),
    FOOT(.55, .55, .035, -.005, .08, 0, new Chain(.65, .16, .07, 1.90, .80, .64, 32, 370));

    /** 伸手与摆腿的位移上限以链长为单位，转角与角速度分别为度和度/秒。 */
    public record Chain(double primary, double parent, double adjacent, double hz, double damping,
                        double reach, double angle, double speed) {}
    private final double push, pull, torso, head, pelvis, arm;
    private final Chain chain;

    LocalImpactProfile(double push, double pull, double torso, double head, double pelvis, double arm, Chain chain) {
        this.push = push;
        this.pull = pull;
        this.torso = torso;
        this.head = head;
        this.pelvis = pelvis;
        this.arm = arm;
        this.chain = chain;
    }

    LocalImpactProfile(double push, double pull, double torso, double head, double pelvis, double arm) {
        this(push, pull, torso, head, pelvis, arm, null);
    }

    public static LocalImpactProfile of(HitRegion region) {
        if (region.arm()) return switch (region.segment()) {
            case 0 -> UPPER_ARM;
            case 1 -> FOREARM;
            default -> HAND;
        };
        if (region.leg()) return switch (region.segment()) {
            case 0 -> THIGH;
            case 1 -> SHIN;
            default -> FOOT;
        };
        return switch (region) {
            case HEAD -> HEAD;
            case CHEST -> CHEST;
            case WAIST -> WAIST;
            case EAR_LEFT, EAR_RIGHT -> EAR;
            case TAIL -> TAIL;
            default -> throw new IllegalArgumentException(region.name());
        };
    }

    public double magnitude(boolean pulling) { return pulling ? pull : push; }
    public double torso() { return torso; }
    public double head() { return head; }
    public double pelvis() { return pelvis; }
    public double arm() { return arm; }
    public Chain chain() { return chain; }
    public double armBalance() { return arm + .60 * torso + .22 * pelvis; }
    public double support() {
        // 下肢受力也改变支撑判断。只有当前重心确实越界时，已有的步态规划器才会迈步。
        double local = this == THIGH || this == SHIN || this == FOOT ? .90 * chain.primary : 0;
        return pelvis + .65 * torso + local;
    }
}
