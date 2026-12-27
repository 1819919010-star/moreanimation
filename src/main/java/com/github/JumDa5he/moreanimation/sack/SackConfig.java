package com.github.JumDa5he.moreanimation.sack;

import net.minecraftforge.common.ForgeConfigSpec;

public final class SackConfig {
    public static final ForgeConfigSpec SERVER_SPEC;
    public static final ForgeConfigSpec CLIENT_SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED, ALLOW_WILD, EXTERNAL_IMPACT;
    public static final ForgeConfigSpec.BooleanValue OPEN_RENDER, CLOSED_RENDER;
    public static final ForgeConfigSpec.DoubleValue SCALE;

    static {
        var server = new ForgeConfigSpec.Builder();
        ENABLED = server.define("enableMaidSack", true);
        ALLOW_WILD = server.define("allowWildMaidSack", true);
        EXTERNAL_IMPACT = server.define("allowExternalImpactWhileSacked", true);
        SERVER_SPEC = server.build();
        var client = new ForgeConfigSpec.Builder();
        OPEN_RENDER = client.define("enableOpenSackRender", true);
        CLOSED_RENDER = client.define("enableClosedSackRender", true);
        SCALE = client.defineInRange("sackRenderScale", 1.0, 0.5, 2.0);
        CLIENT_SPEC = client.build();
    }

    private SackConfig() {}
}
