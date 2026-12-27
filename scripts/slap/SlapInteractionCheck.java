import com.github.JumDa5he.moreanimation.client.SlapComboState;
import com.github.JumDa5he.moreanimation.client.SlapMilestoneState;
import com.github.JumDa5he.moreanimation.compat.network.FaceSlapStroke;

public final class SlapInteractionCheck {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        FaceSlapStroke stroke = new FaceSlapStroke();
        stroke.begin(.85, .5, 0);
        check(stroke.move(.7, .5, 50) == 0, "short movement");
        check(stroke.move(.5, .5, 150) == -1, "right to left");
        check(stroke.move(.45, .5, 200) == 0, "same stroke not counted twice");
        check(stroke.move(.6, .5, 250) == 0, "partial reverse");
        check(stroke.move(.8, .5, 350) == 1, "held left to right");
        check(stroke.move(.63, .5, 400) == 0, "partial second reverse");
        check(stroke.move(.45, .5, 500) == -1, "third hit without releasing");
        stroke.end();
        check(stroke.move(.9, .5, 600) == 0, "release stops strokes");

        stroke = new FaceSlapStroke();
        stroke.begin(.2, .5, 0);
        for (int i = 1; i <= 20; i++) check(stroke.move(.2 + i * .015, .5, i * 50) == 0, "slow drag");
        stroke = new FaceSlapStroke();
        stroke.begin(.2, .5, 0);
        check(stroke.move(.53, .5, 200) == 0, "moderately fast face drag below new speed threshold");
        stroke = new FaceSlapStroke();
        stroke.begin(.2, .5, 0);
        check(stroke.move(.45, .5, 50) == 0, "fast but short drag below new distance threshold");
        stroke = new FaceSlapStroke();
        stroke.begin(.2, .2, 0);
        check(stroke.move(.65, .4, 150) == 0, "diagonal is not a slap");
        stroke = new FaceSlapStroke();
        stroke.begin(.2, .5, 0);
        check(stroke.move(.21, .5, 50) == 0, "click jitter");
        check(stroke.move(.8, .5, 5000) == 0, "stale stroke");

        SlapComboState combo = new SlapComboState();
        check(combo.count(5000) == 0, "initially hidden");
        combo.confirm(5000);
        check(combo.count(5000) == 1, "first confirmed hit");
        combo.confirm(6999);
        check(combo.count(6999) == 2, "within two seconds continues combo");
        check(combo.count(8998) == 2, "timeout not early");
        check(combo.count(8999) == 0, "exact two seconds resets");
        combo.confirm(9000);
        check(combo.count(9000) == 1, "restart at one");
        combo.clear();
        check(combo.count(9001) == 0, "exit clears immediately");
        SlapMilestoneState milestone = new SlapMilestoneState();
        int awards = 0;
        long now = 10000;
        for (int hit = 1; hit <= 200; hit++) {
            now += 100;
            int confirmed = combo.confirm(now);
            boolean awarded = milestone.confirm(confirmed, now);
            check(awarded == (hit % 100 == 0), "only multiples of 100 celebrate");
            if (awarded) {
                awards++;
                check(!milestone.confirm(confirmed, now), "same milestone cannot award twice");
                for (int frame = 0; frame < 100; frame++) {
                    check(milestone.visibleCount(now + frame) == hit, "render does not award/reset");
                }
            }
        }
        check(awards == 2, "exactly one award at 100 and 200");
        check(combo.count(now + 1799) == 200, "normal combo independent of milestone");
        check(milestone.visibleCount(now + 1799) == 200, "milestone lasts 1.8 seconds");
        check(milestone.visibleCount(now + 1800) == 0, "milestone text expires");
        check(combo.count(now + 1999) == 200, "normal combo still visible");
        check(combo.count(now + 2000) == 0, "normal timeout unchanged");
        now += 2001;
        for (int hit = 1; hit <= 100; hit++) {
            now += 100;
            check(milestone.confirm(combo.confirm(now), now) == (hit == 100), "new chain can award 100 again");
        }
        combo.clear();
        milestone.clear();
        check(combo.count(now) == 0 && milestone.visibleCount(now) == 0, "exit clears both layers");
        System.out.println("PASS: 100/200 award exactly once, render polling, independent expiry, new chain re-award, exit cleanup");
        System.out.println("PASS: held alternating slap, duplicate rejection, stricter speed/distance/axis gates, release and combo timeout/reset");
    }
}
