package com.github.JumDa5he.moreanimation.sleepblanket;

/** 坐标单位为格，纵向从床头外沿向床脚增长；全部美术尺寸集中在此。 */
public final class BlanketShape {
    public static final float WIDTH = 1.04F;
    public static final float HEAD_OPENING_LENGTH = 0.88F;
    public static final float LENGTH = 1.15F;
    public static final float EDGE_HEIGHT = 0.59F;
    public static final float CROWN_RISE = 0.30F;
    public static final float SIDE_DROP = 0.25F;
    public static final float HEM_FLARE = 0.055F;
    public static final float FOLD_DEPTH = 0.022F;
    public static final float HEM_WAVE = 0.025F;
    public static final float SURFACE_OFFSET = 0.002F;
    public static final int LENGTH_SEGMENTS = 16;
    public static final int DRAPE_SEGMENTS = 3;
    public static final float[] CROSS_X = {-0.5F, -0.43F, -0.34F, -0.2F, 0, 0.2F, 0.34F, 0.43F, 0.5F};
    public static final float[] CROSS_RISE = {0, 0.24F, 0.64F, 0.92F, 1, 0.92F, 0.64F, 0.24F, 0};

    // 固定褶皱只改变网格，不随时间抖动，也不读取角色骨骼。
    public static float fold(float t) { return (float) Math.sin(t * Math.PI * 6); }
    public static float topHeight(int column, float t) {
        float foot = Math.max(0, (t - 0.58F) / 0.42F);
        float taper = 1 - 0.90F * foot * foot * (3 - 2 * foot);
        float rise = CROSS_RISE[column];
        return EDGE_HEIGHT + rise * CROWN_RISE * taper + FOLD_DEPTH * fold(t) * (0.35F + 0.65F * rise);
    }
    public static float hemHeight(float t) { return EDGE_HEIGHT - SIDE_DROP + HEM_WAVE * fold(t); }
    public static float sideX(int side, float t, float drop) {
        return side * (WIDTH / 2 + drop * (HEM_FLARE + FOLD_DEPTH * fold(t)));
    }
    private BlanketShape() {}
}

