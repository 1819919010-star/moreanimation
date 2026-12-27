package com.github.JumDa5he.moreanimation.sack;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class SackConfig {
    public static final ModConfigSpec SERVER_SPEC;
    public static final ModConfigSpec CLIENT_SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED, ALLOW_WILD, EXTERNAL_IMPACT;
    public static final ModConfigSpec.BooleanValue OPEN_RENDER, CLOSED_RENDER;
    public static final ModConfigSpec.DoubleValue SCALE;

    static {
        var server = new ModConfigSpec.Builder();
        ENABLED = server.define("enableMaidSack", true);
        ALLOW_WILD = server.define("allowWildMaidSack", true);
        EXTERNAL_IMPACT = server.define("allowExternalImpactWhileSacked", true);
        SERVER_SPEC = server.build();
        var client = new ModConfigSpec.Builder();
        OPEN_RENDER = client.define("enableOpenSackRender", true);
        CLOSED_RENDER = client.define("enableClosedSackRender", true);
        SCALE = client.defineInRange("sackRenderScale", 1.0, 0.5, 2.0);
        CLIENT_SPEC = client.build();
    }

    private SackConfig() {}
}
