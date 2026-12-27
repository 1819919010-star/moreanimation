package com.github.JumDa5he.moreanimation.sleepblanket;

/** 同一条时间线驱动手和被沿。头在被内时改为从内侧往外推，避免手从被面上方穿回去。 */
public record BlanketTuck(double reach, double pinch, double offset, double lift, double left, double right,
                          double free, double drop, double progress, boolean first, boolean inside) {
    public static final int DURATION = BlanketRoutine.FIRST.duration;
    static final BlanketTuck REST = new BlanketTuck(0, 0, 0, 0, 0, 0, 0, 0, 1, false, false);

    static double curve(double t, double start, double end) {
        return BlanketFold.ease((t - start) / (end - start));
    }

    private double distance(double x) {
        return Math.min(Double.isFinite(left) ? Math.abs(x - left) : 2, Double.isFinite(right) ? Math.abs(x - right) : 2);
    }

    double rise(double x) {
        if (lift == 0) return 0;
        double dx = distance(x);
        return lift * (.22 * (1 - BlanketFold.ease(dx / .70)) + .78 * Math.exp(-dx * dx / .043));
    }

    /** 手能触及的一小段被沿先收拢，远侧保持下垂，等布料被带动后才跟上。 */
    double front(double x, double head, double length) {
        if (inside || this == REST) return head;
        double initial = first ? Math.min(length * .73, free) : head;
        if (initial <= offset || reach <= 0) return initial;
        double d = distance(x);
        double gather = curve(reach, 0, .98) * (.25 + .75 * Math.exp(-d * d / .042));
        return initial - (initial - offset) * gather;
    }

    static BlanketTuck at(double age) {
        return at(BlanketRoutine.FIRST, age);
    }

    static BlanketTuck at(BlanketRoutine action, double age) {
        if (age >= action.duration || action == BlanketRoutine.REST || action.kick()) return REST;
        boolean first = action == BlanketRoutine.FIRST, inside = action == BlanketRoutine.UNCOVER;
        double t = inside ? age * (66. / 58.) : age;
        // 被子先落在大腿上，留出短暂的静止时间，手指抓稳后才开始移动。
        double reach = curve(t, 7, 19) * (1 - curve(t, 53, 66));
        double pinch = curve(t, 15, 19) * (1 - curve(t, 49, 54));
        double pull = curve(t, 23, 49);
        double lift = curve(t, 19, 30) * (1 - curve(t, 37, 52));
        double edge = .74 * (1 - pull);
        double drop = first ? .195 * (1 - curve(t, -2, 7)) : 0;
        return new BlanketTuck(reach, pinch, edge, (inside ? .118 : .196) * lift, -.205, .205,
                edge, drop, pull, first, inside);
    }
}
