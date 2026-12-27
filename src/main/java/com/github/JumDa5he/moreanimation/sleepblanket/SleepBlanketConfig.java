package com.github.JumDa5he.moreanimation.sleepblanket;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class SleepBlanketConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.BooleanValue AUTO_MAID;
    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        ENABLED = builder.comment("启用女仆睡觉时使用地毯盖被子的实验功能。关闭后返还已投入的地毯。")
                .define("enableSleepBlanketExperimental", true);
        AUTO_MAID = builder.comment("女仆进入真实床上睡眠后，从自己的双手或背包取一块地毯自动盖被。关闭仅停止新的自动盖被，已有被子仍正常返还。")
                .define("enableMaidAutoBlanket", true);
        SPEC = builder.build();
    }
    private SleepBlanketConfig() {}
}
