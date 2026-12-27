package com.github.JumDa5he.moreanimation.sleepblanket;

/** 服务端只发动作和开始时刻。各端共享结束状态，不传逐帧网格和骨骼。 */
enum BlanketRoutine {
    REST(0), FIRST(66), RETUCK(66), UNCOVER(58), KICK_LEFT(31), KICK_RIGHT(31);

    private static final BlanketRoutine[] TYPES = values();

    final int duration;

    BlanketRoutine(int duration) {
        this.duration = duration;
    }

    boolean kick() {
        return this == KICK_LEFT || this == KICK_RIGHT;
    }

    long clock(long tick) {
        return (tick << 3) | ordinal();
    }

    static BlanketRoutine at(long clock) {
        int index = (int) (clock & 7);
        return index >= TYPES.length ? REST : TYPES[index];
    }

    static BlanketRoutine next(BlanketFold fold, boolean left) {
        if (fold.hooded()) return UNCOVER;
        if (!fold.closed()) return RETUCK;
        return left ? KICK_LEFT : KICK_RIGHT;
    }

    /** 蒙住头时先推开到领口，另一侧或床尾还没盖好则稍后另做拉被动作。 */
    BlanketFold finish(BlanketFold from) {
        return switch (this) {
            case UNCOVER -> new BlanketFold(Math.max(0, from.headLeft()), Math.max(0, from.headRight()),
                    from.footLeft(), from.footRight());
            case KICK_LEFT -> new BlanketFold(0, 0, 1120, 196);
            case KICK_RIGHT -> new BlanketFold(0, 0, 196, 1120);
            case FIRST, RETUCK -> BlanketFold.CLOSED;
            default -> from;
        };
    }

    static int delay(BlanketFold fold, float random) {
        // 松手才计时，持续拖动、掉线宽限期和已暂停的世界都不会抢走被子。
        if (fold.hooded()) return 54 + (int) (random * 30);
        if (!fold.closed()) return 106 + (int) (random * 54);
        return 600 + (int) (random * 720);
    }
}
