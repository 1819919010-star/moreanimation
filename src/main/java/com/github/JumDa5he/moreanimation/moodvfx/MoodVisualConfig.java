package com.github.JumDa5he.moreanimation.moodvfx;

import net.minecraftforge.common.ForgeConfigSpec;

public final class MoodVisualConfig {
    public static final ForgeConfigSpec SERVER_SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLE_RANDOM_MOOD_VISUALS;
    public static final ForgeConfigSpec.IntValue RANDOM_MOOD_VISUAL_CHANCE_PERCENT;
    public static final ForgeConfigSpec.IntValue CHIJING_KILL_MAX_HEALTH_THRESHOLD;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        ENABLE_RANDOM_MOOD_VISUALS = builder.comment("允许空闲女仆随机显示太阳彩虹或问号，仅为视觉装饰。")
                .translation("config.moreanimation.enableRandomMoodVisuals")
                .define("enableRandomMoodVisuals", true);
        RANDOM_MOOD_VISUAL_CHANCE_PERCENT = builder.comment("每只女仆每1200刻检查一次，太阳和彩虹与问号合计触发概率，单位百分比。")
                .translation("config.moreanimation.randomMoodVisualChancePercent")
                .defineInRange("randomMoodVisualChancePercent", 10, 0, 100);
        CHIJING_KILL_MAX_HEALTH_THRESHOLD = builder.comment("主人击杀生物时，其实际最大生命值严格超过此值才请求吃惊表情；包含已生效的属性修正。")
                .translation("config.moreanimation.chijingKillMaxHealthThreshold")
                .defineInRange("chijingKillMaxHealthThreshold", 100, 1, 1024);
        SERVER_SPEC = builder.build();
    }

    /** 每次事件读取当前服务端配置，配置重载后不保留旧阈值。 */
    public static int getChijingKillMaxHealthThreshold() {
        return CHIJING_KILL_MAX_HEALTH_THRESHOLD.get();
    }

    private MoodVisualConfig() {}
}
