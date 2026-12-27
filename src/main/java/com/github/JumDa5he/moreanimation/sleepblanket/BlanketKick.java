package com.github.JumDa5he.moreanimation.sleepblanket;

/** 侧别取床的横轴，侧卧翻身后也由靠该侧的腿带动同一片布。 */
public record BlanketKick(int side, double bend, double stretch, double advance) {
    public static final BlanketKick REST = new BlanketKick(0, 0, 0, 0);

    static BlanketKick at(BlanketRoutine action, double age) {
        int side = action == BlanketRoutine.KICK_LEFT ? -1 : 1;
        double bend = BlanketTuck.curve(age, 0, 9) * (1 - BlanketTuck.curve(age, 9, 17));
        double stretch = BlanketTuck.curve(age, 8, 15) * (1 - BlanketTuck.curve(age, 17, 30));
        double rebound = BlanketTuck.curve(age, 16, 20) * (1 - BlanketTuck.curve(age, 20, 29));
        return new BlanketKick(side, bend + .31 * rebound, stretch,
                BlanketTuck.curve(age, 6, 18) + .11 * rebound);
    }

    /** 远处的布够不到时，先屈膝把被角带到手边。盖好脚部时再往床尾舒展。 */
    static BlanketKick assist(BlanketFold fold, double age) {
        int head = Math.max(fold.headLeft(), fold.headRight()), foot = Math.max(fold.footLeft(), fold.footRight());
        if (head < 1400 && foot < 480) return REST;
        int side = fold.headLeft() + fold.footLeft() > fold.headRight() + fold.footRight() ? -1 : 1;
        double pull = BlanketTuck.curve(head, 1400, 3200) * BlanketTuck.curve(age, 1, 12) * (1 - BlanketTuck.curve(age, 13, 27));
        double push = BlanketTuck.curve(foot, 480, 2000) * BlanketTuck.curve(age, 21, 34) * (1 - BlanketTuck.curve(age, 36, 52));
        return new BlanketKick(side, .8 * pull + .32 * push, .71 * push, 0);
    }

    public boolean moving() {
        return bend > .0001 || stretch > .0001;
    }

    double rise(double x, double z) {
        if (!moving()) return 0;
        double dx = x - side * (.145 + .065 * stretch);
        double dz = z - (1.45 - .24 * bend + .26 * stretch);
        return (.175 * bend + .115 * stretch) * Math.exp(-dx * dx / .061 - dz * dz / .105);
    }
}
