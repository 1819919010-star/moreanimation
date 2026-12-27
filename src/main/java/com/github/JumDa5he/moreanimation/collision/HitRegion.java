package com.github.JumDa5he.moreanimation.collision;

/**
 * 网络只接受有明确几何和受力规则的部位。
 */
public enum HitRegion {
    HEAD, CHEST, WAIST,
    LEFT_UPPER_ARM(1, 0), LEFT_FOREARM(1, 1), LEFT_HAND(1, 2),
    RIGHT_UPPER_ARM(2, 0), RIGHT_FOREARM(2, 1), RIGHT_HAND(2, 2),
    LEFT_THIGH(3, 0), LEFT_SHIN(3, 1), LEFT_FOOT(3, 2),
    RIGHT_THIGH(4, 0), RIGHT_SHIN(4, 1), RIGHT_FOOT(4, 2),
    EAR_LEFT, EAR_RIGHT, TAIL;

    private final int limb, segment;

    HitRegion() {
        this(0, -1);
    }

    HitRegion(int limb, int segment) {
        this.limb = limb;
        this.segment = segment;
    }

    public boolean arm() {
        return limb == 1 || limb == 2;
    }

    public boolean leg() {
        return limb == 3 || limb == 4;
    }

    public boolean left() {
        return limb == 1 || limb == 3 || this == EAR_LEFT;
    }

    public boolean ear() {
        return this == EAR_LEFT || this == EAR_RIGHT;
    }

    public boolean appendage() {
        return ear() || this == TAIL;
    }

    /**
     * 同一条承重路径的左右两侧共用长度先验，具体关节位置仍由当前模型量取。
     */
    public enum Support {
        HEAD(.82, .50), EAR(1.01, .44), CHEST(.64, .46), WAIST(.47, .48),
        ARM(.74, .58), LEG(.47, .75), TAIL(.48, 1.30);

        final double level, maxLength;

        Support(double level, double maxLength) {
            this.level = level;
            this.maxLength = maxLength;
        }
    }

    public Support support() {
        return switch (this) {
            case HEAD -> Support.HEAD;
            case CHEST -> Support.CHEST;
            case WAIST -> Support.WAIST;
            case EAR_LEFT, EAR_RIGHT -> Support.EAR;
            case LEFT_UPPER_ARM, LEFT_FOREARM, LEFT_HAND, RIGHT_UPPER_ARM, RIGHT_FOREARM, RIGHT_HAND -> Support.ARM;
            case LEFT_THIGH, LEFT_SHIN, LEFT_FOOT, RIGHT_THIGH, RIGHT_SHIN, RIGHT_FOOT -> Support.LEG;
            case TAIL -> Support.TAIL;
        };
    }

    public boolean loadBearing() {
        return support() != null;
    }

    /**
     * 耳尾的部位编号表示根、中、尖。精确到哪一节由锁定的模型骨名决定。
     */
    public double transmission(int boneId) {
        if (ear()) return boneId == 0 ? .42 : boneId == 1 ? .28 : .18;
        if (this == TAIL) return boneId == 0 ? .96 : boneId == 1 ? .70 : .44;
        return 1;
    }

    public int segment() {
        return segment;
    }

    public double multiplier() {
        return switch (this) {
            case HEAD -> CollisionReactionConfig.HEAD_IMPACT.get();
            case CHEST -> CollisionReactionConfig.CHEST_IMPACT.get();
            case WAIST -> CollisionReactionConfig.WAIST_IMPACT.get();
            default -> 1;
        };
    }
}
