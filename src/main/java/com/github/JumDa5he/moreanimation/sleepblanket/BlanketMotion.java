package com.github.JumDa5he.moreanimation.sleepblanket;

/** 从同步的四角开度生成连续的布面曲线。抓取平滑追随，松手只落下，不再漂移。 */
final class BlanketMotion {
    record Frame(double headL, double headR, double footL, double footR, int grip, double lift, BlanketTuck tuck,
                 BlanketKick kick) {
        static final Frame FLAT = new Frame(0, 0, 0, 0, BlanketFold.NO_GRIP, 0, BlanketTuck.REST);

        Frame(double headL, double headR, double footL, double footR, int grip, double lift, BlanketTuck tuck) {
            this(headL, headR, footL, footR, grip, lift, tuck, BlanketKick.REST);
        }

        boolean flat() {
            return this == FLAT || headL == 0 && headR == 0 && footL == 0 && footR == 0 && lift == 0
                    && !(tuck.inside() && tuck.reach() > 0) && !kick.moving() && (!tuck.first() || tuck.free() == 0) && tuck.lift() == 0 && tuck.drop() == 0;
        }

        boolean hood() {
            return headL < 0 || headR < 0;
        }

        private static Frame target(BlanketFold fold, int grip) {
            if (fold.closed() && grip == BlanketFold.NO_GRIP) return FLAT;
            return new Frame(fold.headLeft() / (double) BlanketFold.UNIT, fold.headRight() / (double) BlanketFold.UNIT,
                    fold.footLeft() / (double) BlanketFold.UNIT, fold.footRight() / (double) BlanketFold.UNIT,
                    grip, grip == BlanketFold.NO_GRIP ? 0 : .126, BlanketTuck.REST);
        }

        Frame lifted(double height) {
            return new Frame(headL, headR, footL, footR, grip, height, tuck, kick);
        }

        double distance(Frame other) {
            return Math.max(Math.max(Math.abs(headL - other.headL), Math.abs(headR - other.headR)),
                    Math.max(Math.abs(footL - other.footL), Math.abs(footR - other.footR)));
        }
    }

    private long key = -1;
    private Frame from = Frame.FLAT, to = Frame.FLAT, settled = Frame.FLAT;
    private double start, duration, arc;
    private int handle = BlanketFold.NO_GRIP;

    Frame sample(SleepBlanketEntity marker, double time, BlanketReach reach, BlanketSurface.Mesh base) {
        var action = marker.routine();
        if (action == BlanketRoutine.REST) return sample(marker.fold(), marker.grip(), time);
        // 动作的最后一帧已经处在服务端提交的位置，不再把原来的开度重新插值一遍。
        key = -1;
        return animate(action, marker.fold(), time - marker.tuckStart(), reach, base);
    }

    static Frame animate(BlanketRoutine action, BlanketFold fold, double age, BlanketReach reach, BlanketSurface.Mesh base) {
        var tuck = reach.fit(BlanketTuck.at(action, age), base);
        var kick = action.kick() ? BlanketKick.at(action, age)
                : action == BlanketRoutine.RETUCK ? BlanketKick.assist(fold, age) : BlanketKick.REST;
        var target = action.finish(fold);
        double travel = action.kick() ? kick.advance() : tuck.progress();
        double feet = action == BlanketRoutine.RETUCK ? BlanketTuck.curve(age, 24, 52) : travel;
        return new Frame(mix(fold.headLeft(), target.headLeft(), travel), mix(fold.headRight(), target.headRight(), travel),
                mix(fold.footLeft(), target.footLeft(), feet), mix(fold.footRight(), target.footRight(), feet),
                BlanketFold.NO_GRIP, 0, tuck, kick);
    }

    private static double mix(int from, int to, double progress) {
        return (from + (to - from) * progress) / BlanketFold.UNIT;
    }

    Frame sample(BlanketFold next, int grip, double time) {
        long packed = next.held(grip);
        if (packed != key) {
            var target = Frame.target(next, grip);
            from = key == -1 ? target : at(time);
            double travel = from.distance(target);
            // 短按快速掀起、整床盖回时有翻布弧线；拖动和小幅微调只用短插值。
            boolean flip = grip == BlanketFold.NO_GRIP && travel > .16 && to.distance(target) > .16;
            handle = grip != BlanketFold.NO_GRIP ? grip : from.grip();
            if (flip && handle == BlanketFold.NO_GRIP) {
                double l = Math.abs(from.headL - target.headL), r = Math.abs(from.headR - target.headR);
                double fl = Math.abs(from.footL - target.footL), fr = Math.abs(from.footR - target.footR);
                handle = BlanketFold.grip(.45 * ((r + fr) - (l + fl)) / travel, fl + fr > l + r);
            }
            start = time;
            duration = flip ? 8 + 8 * travel : grip == BlanketFold.NO_GRIP ? 4 : 2;
            arc = flip ? .19 * Math.sqrt(travel) : 0;
            to = target;
            settled = grip == BlanketFold.NO_GRIP ? to : to.lifted(.038);
            key = packed;
        }
        return at(time);
    }

    private Frame at(double time) {
        if (from == to || time >= start + duration) {
            if (settled == to) return to;
            // 手指仍捏着这一小块，但停止拖动后不再把整个开口架在空中。
            double weight = BlanketTuck.curve(time - start - duration, 0, 6);
            return weight == 1 ? settled : to.lifted(to.lift + (settled.lift - to.lift) * weight);
        }
        double t = BlanketFold.ease((time - start) / duration), s = 1 - t;
        return new Frame(s * from.headL + t * to.headL, s * from.headR + t * to.headR,
                s * from.footL + t * to.footL, s * from.footR + t * to.footR,
                handle, s * from.lift + t * to.lift + arc * 4 * t * s, BlanketTuck.REST);
    }
}
