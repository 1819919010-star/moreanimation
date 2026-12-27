package com.github.JumDa5he.moreanimation.sleepblanket;

import net.minecraftforge.common.ForgeConfigSpec;

/** 仅控制客户端被面生成；不改变服务端的地毯生命周期。 */
public final class BlanketRenderConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue CONTOUR;
    public static final ForgeConfigSpec.BooleanValue DEBUG;
    public static final ForgeConfigSpec.BooleanValue RENDER;
    public static final ForgeConfigSpec.IntValue INTERVAL;
    public static final ForgeConfigSpec.IntValue PER_FRAME;
    static {
        var builder = new ForgeConfigSpec.Builder();
        RENDER = builder.comment("显示睡眠被子；关闭仅隐藏本地效果，不改变地毯返还。")
                .define("renderSleepBlanket", true);
        CONTOUR = builder.comment("使用当前可见模型的轮廓生成被子；关闭时回退为原固定被面。")
                .define("modelAwareBlanket", true);
        DEBUG = builder.comment("显示被子支撑体、头部开口及边界，仅用于调试。")
                .define("blanketContourDebug", false);
        INTERVAL = builder.comment("近处姿态采样的最小间隔，单位为游戏刻；静止姿态复用已生成被面。")
                .defineInRange("blanketPoseIntervalTicks", 2, 2, 10);
        PER_FRAME = builder.comment("每帧最多采样的被子数量；另有共享时间预算，避免多女仆集中重建。")
                .defineInRange("blanketCapturesPerFrame", 2, 1, 4);
        SPEC = builder.build();
    }
    private BlanketRenderConfig() {}
}
