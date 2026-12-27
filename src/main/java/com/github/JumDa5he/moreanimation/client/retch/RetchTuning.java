package com.github.JumDa5he.moreanimation.client.retch;

/** 呕吐初版的视觉与开销参数；长度为世界格，速度为每逻辑刻的位移。 */
public final class RetchTuning {
    public static final float ALPHA = .68f;
    public static final int STREAM_COUNT = 5, CENTER_STREAM = STREAM_COUNT / 2;
    public static final float RIBBON_BAND_WIDTH = .024f, RIBBON_DEPTH = .023f;
    public static final float STREAM_SPACING = RIBBON_BAND_WIDTH;
    public record StreamColor(float red, float green, float blue) {}
    // 按角色正面观察者的左到右排列，中央蓝色始终使用原发射位置。
    private static final java.util.List<StreamColor> COLORS = java.util.List.of(
            new StreamColor(1f, .12f, .15f), new StreamColor(1f, .90f, .08f),
            new StreamColor(.12f, .40f, 1f), new StreamColor(.12f, 1f, .24f),
            new StreamColor(.75f, .15f, 1f));
    public static final float STREAM_WIDTH = .023f, STREAM_MIN_LENGTH = .08f, STREAM_MAX_LENGTH = .20f;
    public static final float DROP_WIDTH = .026f, DROP_LENGTH = .050f;
    public static final double INITIAL_DOWN_SPEED = .045, GRAVITY = .012, MAX_DOWN_SPEED = .24;
    public static final int STRONG_INTERVAL = 2, WEAK_INTERVAL = 3, LIFETIME = 30;
    public static final int SNAPSHOT_MAX_AGE = 2, MAX_EMITTERS = 64, MAX_DROPS = 256, MAX_DROPS_PER_MAID = 20;
    public static final double VIEW_DISTANCE_SQUARED = 32 * 32, MAX_ENTITY_DISPLACEMENT_SQUARED = .16;
    public static final double OPEN_FROM_TICK = 22, CLOSE_AT_TICK = 125;
    public static final float MIN_OPENING = .08f;

    private RetchTuning() {}

    public static float laneOffset(int lane) { return (lane - CENTER_STREAM) * STREAM_SPACING; }
    public static float bandEdge(int edge) { return (edge - STREAM_COUNT * .5f) * RIBBON_BAND_WIDTH; }
    public static StreamColor color(int lane) { return COLORS.get(lane); }

    public static boolean emissionTime(double age) {
        return age >= OPEN_FROM_TICK && age < CLOSE_AT_TICK;
    }

    public static float strength(double age, float opening) {
        if (!emissionTime(age) || !Float.isFinite(opening) || opening < MIN_OPENING) return 0;
        float closing = (float) Math.min(1, (CLOSE_AT_TICK - age) / 5);
        return Math.max(0, Math.min(1, opening)) * closing;
    }

    public static float streamLength(float strength) {
        return STREAM_MIN_LENGTH + (STREAM_MAX_LENGTH - STREAM_MIN_LENGTH) * strength;
    }

    public static int interval(float strength) {
        return strength >= .45f ? STRONG_INTERVAL : WEAK_INTERVAL;
    }
}
