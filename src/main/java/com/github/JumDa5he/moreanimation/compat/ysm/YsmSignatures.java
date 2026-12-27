package com.github.JumDa5he.moreanimation.compat.ysm;

/**
 * 注入筛选与运行时绑定共用实际签名。这里仅存放常量，不加载任何选装模组或客户端类型。
 */
public final class YsmSignatures {
    public static final String ID = "yes_steve_model";
    public static final String PREFIX = "com.elfmcys.yesstevemodel.";
    public static final String BASE = PREFIX + "OoO0oo0o0o0oOoo0oOOO0Ooo";
    public static final String MODEL = PREFIX + "o0ooO0ooO00oo0o00Oo00000";
    public static final String BONE = PREFIX + "ooOO0OoOoO0o0o00oO0oo00o";
    public static final String NATIVE_BONE = PREFIX + "oOoOoO0OoOoOOoOO00O000O0";
    public static final String ENTITY = "ooo00OoO00OOOO0oOooOo0Oo";
    public static final String RUNTIME = "O00OOOo00Oo0OO0000oOo0oo";
    public static final String BONES = "OO000o0ooOooooOOOOO0Ooo0";
    public static final String NAME = "OOO0oooOOo00OOooo0OooOOo";

    public static final String RENDERER = PREFIX + "OO0OOoo0ooooOoO0O0o00Ooo";
    public static final String GAZE = PREFIX + "oO0OOOO0OOo0OOoOo0oo0Oo0";
    public static final String VERTICES = PREFIX + "OoooOoo0o0000O0o00o0O0Oo";
    private static final String DRAW = "oOo0OO0O0o000OO0O000oo0o";
    private static final String ANIMATABLE = "Lcom/elfmcys/yesstevemodel/O0OOoooOOoOo0O00O0oOoo0O;";
    private static final String POSE = "Lcom/elfmcys/yesstevemodel/Oo0Oo0O0OoOoO0oooO00O0o0;";
    private static final String DATA = "Lcom/elfmcys/yesstevemodel/OoooO0Ooo0O0o0OO0ooOOooO;";
    private static final String STACK = "Lcom/mojang/blaze3d/vertex/PoseStack;";
    private static final String BUFFERS = "Lnet/minecraft/client/renderer/MultiBufferSource;";
    private static final String CONSUMER = "Lcom/mojang/blaze3d/vertex/VertexConsumer;";
    public static final String RENDER_METHOD = DRAW + "(" + ANIMATABLE
            + "Lnet/minecraft/resources/ResourceLocation;FF" + STACK + BUFFERS + "I)V";
    public static final String CALCULATE_POSE = ANIMATABLE + "oOoo00O0o0oO0o0oO00OO0O0(F)" + POSE;
    public static final String DRAW_MODEL = "Lcom/elfmcys/yesstevemodel/OO0OOoo0ooooOoO0O0o00Ooo;" + DRAW
            + "(Lcom/elfmcys/yesstevemodel/o0ooO0ooO00oo0o00Oo00000;Lcom/elfmcys/yesstevemodel/OoO0oo0o0o0oOoo0oOOO0Ooo;"
            + "FLnet/minecraft/client/renderer/RenderType;" + STACK + BUFFERS + "I" + CONSUMER + "IIFFFF)V";
    public static final String DRAW_ARRAY = DRAW + "()[F";
    public static final String DRAW_LAYERS = DRAW + "(" + ANIMATABLE + "F" + STACK + BUFFERS + "I" + POSE + DATA + ")V";
    public static final String DRAW_VERTICES = DRAW + "(" + CONSUMER
            + "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/elfmcys/yesstevemodel/O0OOo0OoOoo0o0o0oO000o00;[F[FIIIIFFFF)V";
    public static final String GAZE_CTOR = "<init>(Ljava/lang/Object;Lcom/elfmcys/yesstevemodel/OoO0oo0o0o0oOoo0oOOO0Ooo;"
            + POSE + DATA + ")V";

    private YsmSignatures() {
    }
}
