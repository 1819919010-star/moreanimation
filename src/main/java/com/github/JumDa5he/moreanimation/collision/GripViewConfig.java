package com.github.JumDa5he.moreanimation.collision;

import net.minecraftforge.common.ForgeConfigSpec;

/** 仅影响持有者自己的视图，注册配置时不引用客户端渲染类。 */
public final class GripViewConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue FOLLOW;
    public static final ForgeConfigSpec.BooleanValue MARKER;
    public static final ForgeConfigSpec.DoubleValue STRUGGLE;

    static {
        var b = new ForgeConfigSpec.Builder();
        FOLLOW = b.comment("第一人称拎起时，让抓住的骨骼更快跟上横向转动。关闭后完全沿用实体插值。")
                .translation("config.moreanimation.firstPersonGripFollow")
                .define("firstPersonGripFollow", true);
        MARKER = b.comment("在第一人称受力点显示小型空心标记。与准星重叠、开启骨骼调试或隐藏界面时不显示。")
                .translation("config.moreanimation.showGripPoint")
                .define("showGripPoint", true);
        STRUGGLE = b.comment("悬空时自由手脚的挣扎幅度。设为 0 只保留惯性摆动。")
                .translation("config.moreanimation.liftStruggleStrength")
                .defineInRange("liftStruggleStrength", 1., 0., 1.5);
        SPEC = b.build();
    }

    private GripViewConfig() {}
}
