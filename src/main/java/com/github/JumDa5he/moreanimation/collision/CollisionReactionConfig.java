package com.github.JumDa5he.moreanimation.collision;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 世界级服务端配置，由 Forge 同步给观察该世界的客户端。 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class CollisionReactionConfig {
    private static final ForgeConfigSpec.Builder B = new ForgeConfigSpec.Builder();
    static { B.push("collisionReaction"); }
    public static final ForgeConfigSpec.BooleanValue ENABLED = B.define("enablePlayerMaidCollisionReaction", true);
    public static final ForgeConfigSpec.DoubleValue MIN_SPEED = B.defineInRange("minImpactSpeed", .02, 0, 3);
    public static final ForgeConfigSpec.DoubleValue FULL_SPEED = B.defineInRange("fullImpactSpeed", .25, .01, 4);
    public static final ForgeConfigSpec.DoubleValue ROLL = B.defineInRange("maxRollAngle", 29., 0, 30);
    public static final ForgeConfigSpec.DoubleValue PITCH = B.defineInRange("maxPitchAngle", 26., 0, 30);
    public static final ForgeConfigSpec.DoubleValue HEAD = B.defineInRange("maxHeadLagAngle", 12., 0, 12);
    public static final ForgeConfigSpec.DoubleValue FREQUENCY = B.defineInRange("springFrequency", 1.25, 1, 6);
    public static final ForgeConfigSpec.DoubleValue DAMPING = B.defineInRange("dampingRatio", .85, .6, 1);
    public static final ForgeConfigSpec.BooleanValue ARMS = B.define("armReactionEnabled", true);
    public static final ForgeConfigSpec.DoubleValue ARM_SPREAD = B.defineInRange("armSpreadAngle", 18., 0, 24);
    public static final ForgeConfigSpec.DoubleValue TORSO_OFFSET = B.defineInRange("maxTorsoVisualOffset", .06, 0, .10);
    public static final ForgeConfigSpec.BooleanValue DEBUG = B.define("debugCollisionReaction", false);
    private static final ForgeConfigSpec.IntValue PROFILE = B.defineInRange("defaultsRevision", 0, 0, Integer.MAX_VALUE);
    static { B.pop(); }
    static { B.push("ActivePushPull"); }
    public static final ForgeConfigSpec.BooleanValue ACTIVE_ENABLED = B.define("enableActivePushPull", true);
    public static final ForgeConfigSpec.DoubleValue ACTIVE_DISTANCE = B.defineInRange("maxInteractionDistance", 3., 1., 6.);
    public static final ForgeConfigSpec.DoubleValue PUSH_IMPULSE = B.defineInRange("manualPushImpulse", .65, .05, 1.);
    public static final ForgeConfigSpec.DoubleValue PULL_IMPULSE = B.defineInRange("manualPullImpulse", .65, .05, 1.);
    public static final ForgeConfigSpec.DoubleValue HEAD_IMPACT = B.defineInRange("headImpactMultiplier", 1., 0., 1.5);
    public static final ForgeConfigSpec.DoubleValue CHEST_IMPACT = B.defineInRange("chestImpactMultiplier", 1., 0., 1.5);
    public static final ForgeConfigSpec.DoubleValue WAIST_IMPACT = B.defineInRange("waistImpactMultiplier", 1., 0., 1.5);
    public static final ForgeConfigSpec.BooleanValue PUSH_FEEDBACK = B.define("enablePushFeedback", true);
    public static final ForgeConfigSpec.BooleanValue PULL_FEEDBACK = B.define("enablePullFeedback", true);
    static { B.pop(); }
    static { B.push("SustainedPushPull"); }
    public static final ForgeConfigSpec.BooleanValue SUSTAINED_ENABLED = B.define("enableSustainedPushPull", true);
    public static final ForgeConfigSpec.BooleanValue CONTINUOUS_PUSH = B.define("enableContinuousPush", true);
    public static final ForgeConfigSpec.BooleanValue CONTINUOUS_PULL = B.define("enableContinuousPull", true);
    public static final ForgeConfigSpec.BooleanValue ROOT_MOVEMENT = B.define("enableRootMovement", true);
    public static final ForgeConfigSpec.BooleanValue LIFT_ENABLED = B.define("enableVerticalLift", true);
    public static final ForgeConfigSpec.DoubleValue LIFT_HEIGHT = B.defineInRange("maxLiftHeight", 2.15, .25, 3.);
    public static final ForgeConfigSpec.DoubleValue LIFT_SPEED = B.defineInRange("maxLiftSpeed", .19, .04, .28);
    public static final ForgeConfigSpec.DoubleValue SWING_SPEED = B.defineInRange("maxSwingSpeed", .78, .04, .90);
    public static final ForgeConfigSpec.BooleanValue THROW_ENABLED = B.define("enableSwingThrow", true);
    public static final ForgeConfigSpec.DoubleValue THROW_TURN = B.defineInRange("throwTurnThreshold", 4.5, 2., 18.);
    public static final ForgeConfigSpec.DoubleValue THROW_SPEED = B.defineInRange("maxThrowSpeed", 1.12, .20, 1.40);
    public static final ForgeConfigSpec.BooleanValue LIFT_REACTIONS = B.define("enableLiftExpressions", true);
    public static final ForgeConfigSpec.BooleanValue LIFT_STEP = B.comment("拎起时允许持有者直接跨上一格，松开或潜行时还原。")
            .translation("config.moreanimation.enableLiftStep").define("enableLiftStep", true);
    public static final ForgeConfigSpec.BooleanValue SLAM_ENABLED = B.comment("快速向下转动视角时，给已经悬空的女仆施加一次下压力。")
            .translation("config.moreanimation.enableLiftSlam").define("enableLiftSlam", true);
    public static final ForgeConfigSpec.DoubleValue SLAM_THRESHOLD = B.comment("向下砸所需的转速，单位为度每刻。")
            .translation("config.moreanimation.slamPitchThreshold").defineInRange("slamPitchThreshold", 5.5, 3., 18.);
    public static final ForgeConfigSpec.BooleanValue GRIP_DAMAGE = B.comment("拎着撞墙、下砸或甩出后撞上方块时结算撞击伤害。原版摔落另按游戏规则处理。")
            .translation("config.moreanimation.enableGripImpactDamage").define("enableGripImpactDamage", true);
    public static final ForgeConfigSpec.DoubleValue MAX_GRIP_DAMAGE = B.comment("一次额外撞击的最大伤害，单位为生命值。额外伤害给女仆保留最后一点生命。")
            .translation("config.moreanimation.maxGripImpactDamage").defineInRange("maxGripImpactDamage", 4., 0., 7.);
    public static final ForgeConfigSpec.DoubleValue HOLD_THRESHOLD = B.defineInRange("holdThreshold", .16, .05, .75);
    public static final ForgeConfigSpec.DoubleValue SESSION_DISTANCE = B.defineInRange("maxSessionDistance", 4.5, 1., 8.);
    public static final ForgeConfigSpec.DoubleValue PUSH_FORCE = B.defineInRange("pushForce", .64, .02, 1.);
    public static final ForgeConfigSpec.DoubleValue PULL_SPRING = B.defineInRange("pullSpringStrength", 2.8, .1, 6.);
    public static final ForgeConfigSpec.DoubleValue PULL_DAMPING = B.defineInRange("pullDamping", .85, .05, 2.);
    public static final ForgeConfigSpec.DoubleValue MAX_PULL_FORCE = B.defineInRange("maxPullForce", .90, .05, 1.);
    public static final ForgeConfigSpec.DoubleValue MAX_GRIP_OFFSET = B.defineInRange("maxGripOffset", .80, .10, 1.25);
    public static final ForgeConfigSpec.DoubleValue MAX_GRIP_SPEED = B.defineInRange("maxGripTargetSpeed", .11, .01, .22);
    public static final ForgeConfigSpec.DoubleValue MAX_ROOT_SPEED = B.defineInRange("maxRootMovementSpeed", .09, .01, .10);
    public static final ForgeConfigSpec.IntValue UPDATE_RATE = B.defineInRange("networkUpdateRate", 10, 2, 10);
    static { B.pop(); }
    public static final ForgeConfigSpec SPEC = B.build();
    private CollisionReactionConfig() {}

    /** 旧存档只升级整组匹配的出厂参数。用户之后选回旧手感也不再覆盖。 */
    @SubscribeEvent public static void migrateDefaults(ServerAboutToStartEvent event) {
        int revision = PROFILE.get();
        if (revision >= 5) return;
        // 只迁移对应版本完整的默认转向参数，已有自定义限速不作改动。
        boolean oldTurn = revision < 4 && SWING_SPEED.get() == .22 && THROW_SPEED.get() == .92;
        boolean priorTurn = revision == 4 && SWING_SPEED.get() == .58 && THROW_SPEED.get() == 1.12;
        if ((oldTurn || priorTurn) && THROW_TURN.get() == 4.5) {
            SWING_SPEED.set(SWING_SPEED.getDefault());
            THROW_SPEED.set(THROW_SPEED.getDefault());
        }
        boolean first = ROLL.get() == 12 && PITCH.get() == 12 && FREQUENCY.get() == 4 && DAMPING.get() == .9;
        boolean second = ROLL.get() == 18 && PITCH.get() == 16 && FREQUENCY.get() == 1.25 && DAMPING.get() == .70;
        boolean stageOneDefaults = revision == 0 && (first || second) && HEAD.get() == 6
                && MIN_SPEED.get() == .04 && FULL_SPEED.get() == .25;
        boolean stageTwoDefaults = ROLL.get() == 22 && PITCH.get() == 20 && HEAD.get() == 10
                && MIN_SPEED.get() == .02 && FULL_SPEED.get() == .25 && FREQUENCY.get() == 1.25
                && DAMPING.get() == .85 && ARM_SPREAD.get() == 16 && TORSO_OFFSET.get() == .06;
        if (revision < 3 && (stageOneDefaults || stageTwoDefaults)) {
            ROLL.set(ROLL.getDefault()); PITCH.set(PITCH.getDefault()); HEAD.set(HEAD.getDefault());
            MIN_SPEED.set(MIN_SPEED.getDefault()); FREQUENCY.set(FREQUENCY.getDefault()); DAMPING.set(DAMPING.getDefault());
        }
        if (revision < 3 && stageTwoDefaults) ARM_SPREAD.set(ARM_SPREAD.getDefault());
        PROFILE.set(5);
        SPEC.save();
    }
}
