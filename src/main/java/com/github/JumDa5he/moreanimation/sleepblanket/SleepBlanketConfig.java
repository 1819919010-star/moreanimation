package com.github.JumDa5he.moreanimation.sleepblanket;

import net.minecraftforge.common.ForgeConfigSpec;

public final class SleepBlanketConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.BooleanValue AUTO_MAID;
    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        ENABLED = builder.comment("启用女仆睡觉时使用地毯盖被子的实验功能。关闭后返还已投入的地毯。")
                .define("enableSleepBlanketExperimental", true);
        AUTO_MAID = builder.comment("女仆进入真实床上睡眠后，从自己的双手或背包取一块地毯自动盖被。关闭仅停止新的自动盖被，已有被子仍正常返还。")
                .define("enableMaidAutoBlanket", true);
        SPEC = builder.build();
    }
    private SleepBlanketConfig() {}
}
