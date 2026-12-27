package com.github.JumDa5he.moreanimation.moodvfx.client;

import net.minecraftforge.common.ForgeConfigSpec;

/** 此配置类不引用渲染类型，专用服务器只注册规格也不会加载客户端。 */
public final class MoodVisualClientConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.BooleanValue DEBUG;
    static {
        var b = new ForgeConfigSpec.Builder();
        ENABLED = b.comment("显示女仆头顶乌云、太阳彩虹和问号；关闭不改变哭泣或任何动画。")
                .define("enableMoodVisualEffects", true);
        DEBUG = b.comment("显示头顶情绪效果的状态、锚点和距离调试信息。有效果时可按 Shift+F8 切换；骨骼调试改绑后用 F8。")
                .define("debugMoodVisualEffects", false);
        SPEC = b.build();
    }
    private MoodVisualClientConfig() {}
}
