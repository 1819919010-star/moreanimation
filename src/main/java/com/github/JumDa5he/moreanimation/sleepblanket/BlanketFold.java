package com.github.JumDa5he.moreanimation.sleepblanket;

/**
 * 四角从各自床沿向内的收拢量，单位为整幅长度的 1/4096。
 * 两端必须给折起的布料留出空间，左右之间的连续插值也不会翻面。
 */
public record BlanketFold(int headLeft, int headRight, int footLeft, int footRight) {
    public static final int UNIT = 4096, LIMIT = 3520, HOOD = 2304;
    public static final int TRAVEL = LIMIT + HOOD;
    // 内衬离地的厚度和网络拾取的下限共用这一数值。
    public static final double MIN_SURFACE_Y = .041;
    static final int GRIP_SHIFT = 50;
    public static final BlanketFold CLOSED = new BlanketFold(0, 0, 0, 0);
    public static final int NO_GRIP = -1, FOOT = 256;

    public BlanketFold {
        headLeft = head(headLeft, 0);
        headRight = head(headRight, 0);
        footLeft = clamp(footLeft, LIMIT - Math.max(0, headLeft));
        footRight = clamp(footRight, LIMIT - Math.max(0, headRight));
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(max, value));
    }

    private static int head(int value, int foot) {
        return Math.max(-HOOD, Math.min(LIMIT - foot, value));
    }

    // 原存档低 48 位仍是原来的四角开度。额外两位记录被头越过领口的方向。
    public long pack() {
        return Math.abs(headLeft) | (long) Math.abs(headRight) << 12 | (long) footLeft << 24 | (long) footRight << 36
                | (headLeft < 0 ? 1L << 48 : 0) | (headRight < 0 ? 1L << 49 : 0);
    }

    long held(int grip) {
        return pack() | (long) (grip + 1) << GRIP_SHIFT;
    }

    public static BlanketFold unpack(long value) {
        if ((value & 0x0000_ffff_ffff_ffffL) == 0) return CLOSED;
        int left = (int) value & 4095, right = (int) (value >>> 12) & 4095;
        return new BlanketFold((value & (1L << 48)) != 0 ? -left : left, (value & (1L << 49)) != 0 ? -right : right,
                (int) (value >>> 24) & 4095, (int) (value >>> 36) & 4095);
    }

    boolean hooded() {
        return headLeft < 0 || headRight < 0;
    }

    boolean closed() {
        return headLeft == 0 && headRight == 0 && footLeft == 0 && footRight == 0;
    }

    public static int grip(double x, boolean foot) {
        return (foot ? FOOT : 0) | clamp((int) Math.round(100 + x * 160), 200);
    }

    public static boolean validGrip(int grip) {
        return grip >= 0 && grip <= FOOT + 200 && (grip & 255) <= 200;
    }

    public static double x(int grip) {
        return ((grip & 255) - 100) / 160.0;
    }

    public static boolean foot(int grip) {
        return (grip & FOOT) != 0;
    }

    static double ease(double value) {
        double t = Math.max(0, Math.min(1, value));
        return t * t * (3 - 2 * t);
    }

    /** 中间留出一小段双手都能拉平的区域，抓角时对边固定。 */
    private static double weight(double x) {
        return 1 - ease((x - .065) / .31);
    }

    public BlanketFold pull(int grip, int delta) {
        if (!validGrip(grip) || delta == 0) return this;
        int left = (int) Math.round(delta * weight(x(grip)));
        int right = (int) Math.round(delta * weight(-x(grip)));
        if (foot(grip)) return new BlanketFold(headLeft, headRight, footLeft + left, footRight + right);
        int l = head(headLeft + left, footLeft), r = head(headRight + right, footRight);
        return new BlanketFold(l, r, spread(headLeft, l, footLeft), spread(headRight, r, footRight));
    }

    /** 拉过领口时逐渐摊开同侧卷起的脚口。抓住一角不带跑另一侧，单独掀脚口仍然可用。 */
    private static int spread(int from, int to, int foot) {
        if (foot == 0 || to >= 0 || to >= from) return foot;
        return (int) Math.round(foot * (double) (HOOD + to) / (HOOD + Math.min(0, from)));
    }

    public int opening(int grip) {
        int left = foot(grip) ? footLeft : headLeft;
        int right = foot(grip) ? footRight : headRight;
        return x(grip) < -.12 ? left : x(grip) > .12 ? right : (left + right) / 2;
    }

    public BlanketFold flip(int grip) {
        double x = x(grip);
        boolean l = x <= .16, r = x >= -.16;
        if (foot(grip)) {
            boolean close = (l && footLeft != 0) || (r && footRight != 0);
            return new BlanketFold(headLeft, headRight, l ? (close ? 0 : LIMIT) : footLeft, r ? (close ? 0 : LIMIT) : footRight);
        }
        boolean close = (l && headLeft != 0) || (r && headRight != 0);
        return new BlanketFold(l ? (close ? 0 : LIMIT - footLeft) : headLeft,
                r ? (close ? 0 : LIMIT - footRight) : headRight, footLeft, footRight);
    }
}
