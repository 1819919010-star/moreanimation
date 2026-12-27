package com.github.JumDa5he.moreanimation.config;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.event.CryDamageCounter;
import net.minecraft.util.RandomSource;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.List;

public class MoreAnimationConfig {
    public static ForgeConfigSpec.IntValue SIT_INTERVAL_SECONDS;
    public static ForgeConfigSpec.DoubleValue SIT_CHANCE;
    public static ForgeConfigSpec.BooleanValue SIT_COME2;
    public static ForgeConfigSpec.BooleanValue SIT_HA;
    public static ForgeConfigSpec.BooleanValue SIT_TASTETAIL;
    public static ForgeConfigSpec.BooleanValue SIT_PEEK, SIT_DRUM, SIT_TICKLE;
    public static ForgeConfigSpec.BooleanValue SIT_SELF_PULL_EAR;

    public static ForgeConfigSpec.IntValue STAND_INTERVAL_SECONDS;
    public static ForgeConfigSpec.DoubleValue STAND_CHANCE;
    public static ForgeConfigSpec.BooleanValue STAND_CIRCLEDANCE;
    public static ForgeConfigSpec.BooleanValue STAND_QUESTION;
    public static ForgeConfigSpec.BooleanValue STAND_LEAN_LOOK;
    public static ForgeConfigSpec.BooleanValue STAND_SELF_PULL_EAR;
    public static ForgeConfigSpec.BooleanValue STAND_ACHIEVEMENT_CLAP, STAND_TERRIFIED;

    public static ForgeConfigSpec.IntValue SLEEP_INTERVAL_SECONDS;
    public static ForgeConfigSpec.DoubleValue SLEEP_CHANCE;
    public static ForgeConfigSpec.BooleanValue SLEEP_COME;
    public static ForgeConfigSpec.BooleanValue SLEEP_SLEEP2;
    public static ForgeConfigSpec.BooleanValue SLEEP_SITUP;
    public static ForgeConfigSpec.DoubleValue INJURED_DAMAGE_THRESHOLD;
    public static ForgeConfigSpec.DoubleValue CRY_DAMAGE_THRESHOLD;
    public static ForgeConfigSpec.BooleanValue WINEFOX_LOW_HEALTH_FOX;
    public static ForgeConfigSpec.BooleanValue AUTO_PET_DEFAULT;
    public static ForgeConfigSpec.BooleanValue AUTO_HUG_DEFAULT;
    public static ForgeConfigSpec.BooleanValue ENABLE_OWNER_APPROACH_BOW;

    public enum OwnerBowMode {ORIGINAL, KNEEL, RANDOM}

    public static ForgeConfigSpec.EnumValue<OwnerBowMode> OWNER_BOW_MODE;

    public static ForgeConfigSpec.BooleanValue ENABLE_AUTO_GROOM_REQUEST;
    public static ForgeConfigSpec.IntValue AUTO_GROOM_INTERVAL_MINUTES, AUTO_GROOM_CHANCE_PERCENT;
    public static final ForgeConfigSpec SPEC;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("grooming");
        ENABLE_AUTO_GROOM_REQUEST = b.comment("旧配置，仅供首次迁移；运行中请编辑世界 serverconfig/moreanimation-grooming-server.toml").translation("config.moreanimation.enableAutoGroomRequest").define("enableAutoGroomRequest", true);
        AUTO_GROOM_INTERVAL_MINUTES = b.comment("旧配置，仅供首次迁移；运行时采用服务端检查间隔").translation("config.moreanimation.autoGroomRequestCheckIntervalMinutes").defineInRange("autoGroomRequestCheckIntervalMinutes", 1, 1, 60);
        AUTO_GROOM_CHANCE_PERCENT = b.comment("旧配置，仅供首次迁移；运行时采用服务端概率").translation("config.moreanimation.autoGroomRequestChancePercent").defineInRange("autoGroomRequestChancePercent", 50, 0, 100);
        b.pop();
        b.push("sit");
        SIT_INTERVAL_SECONDS = b.comment("坐着时动作尝试间隔（秒）").defineInRange("intervalSeconds", 60, 1, 3600);
        SIT_CHANCE = b.comment("坐着时每次尝试触发概率（0~1）").defineInRange("chance", 0.2, 0.0, 1.0);
        SIT_COME2 = b.comment("坐着动作：come2").define("come2", true);
        SIT_SELF_PULL_EAR = b.comment("坐着动作：自己拉耳朵").define("selfpullear", true);
        SIT_HA = b.comment("坐着动作：ha").define("ha", true);
        SIT_PEEK = b.comment("坐姿探尾").define("tail_peek", true);
        SIT_DRUM = b.comment("坐姿敲尾巴").define("tail_drum", true);
        SIT_TICKLE = b.comment("坐姿挠尾巴").define("tail_tickle", true);
        SIT_TASTETAIL = b.comment("坐着动作：tastetail（吃尾巴）").define("tastetail", true);
        b.pop();

        b.push("interaction");
        AUTO_PET_DEFAULT = b.comment("未在终端单独设置的女仆是否允许自动摸头；终端设置优先（默认关闭）")
                .define("autoPetDefault", false);
        AUTO_HUG_DEFAULT = b.comment("未在终端单独设置的女仆是否允许自动拥抱；终端设置优先（默认关闭）")
                .define("autoHugDefault", false);
        ENABLE_OWNER_APPROACH_BOW = b.comment("女仆主人靠近时是否自动行礼（不影响终端手动播放行礼）")
                .define("enableOwnerApproachBow", true);
        OWNER_BOW_MODE = b.comment("主人行礼方式：ORIGINAL 原行礼，KNEEL 跪拜，RANDOM 每次开始时两者各一半概率")
                .translation("config.moreanimation.ownerBowMode").defineEnum("ownerBowMode", OwnerBowMode.ORIGINAL);
        b.pop();

        b.push("winefox");
        WINEFOX_LOW_HEALTH_FOX = b.comment("酒狐生命值低于 20% 时是否变为狐狸形态（全局开关）")
                .define("lowHealthFoxForm", true);
        b.pop();

        b.push("crying");
        CRY_DAMAGE_THRESHOLD = b.comment("累计受伤哭泣阈值：连续受伤间隔不超过30秒，实际生命损失累计达到阈值后哭泣。范围10～100，默认20。")
                .translation("config.moreanimation.cryDamageThreshold").defineInRange("cryDamageThreshold", 20.0, 10.0, 100.0);
        b.pop();

        b.push("injured");
        INJURED_DAMAGE_THRESHOLD = b.comment("单次受到至少多少点最终伤害时播放重伤倒地动画（无冷却）")
                .defineInRange("damageThreshold", 10.0, 0.1, 2048.0);
        b.pop();

        b.push("stand");
        STAND_INTERVAL_SECONDS = b.comment("站着时动作尝试间隔（秒）").defineInRange("intervalSeconds", 60, 1, 3600);
        STAND_CHANCE = b.comment("站着时每次尝试触发概率（0~1）").defineInRange("chance", 0.2, 0.0, 1.0);
        STAND_CIRCLEDANCE = b.comment("站着动作：circledance").define("circledance", true);
        STAND_SELF_PULL_EAR = b.comment("站着动作：自己拉耳朵").define("selfpullear", true);
        STAND_ACHIEVEMENT_CLAP = b.comment("站着动作：鼓掌；沿用原站立检查周期和总概率").define("achievementClap", true);
        STAND_TERRIFIED = b.comment("站着动作：害怕；沿用原站立检查周期和总概率").define("terrified", true);
        STAND_QUESTION = b.comment("站着动作：!??!").define("question", true);
        STAND_LEAN_LOOK = b.comment("站着动作：侧头看，抽中后左右各一半概率")
                .translation("config.moreanimation.stand.leanLook").define("leanLook", true);
        b.pop();

        b.push("sleep");
        SLEEP_INTERVAL_SECONDS = b.comment("睡觉时动作尝试间隔（秒）").defineInRange("intervalSeconds", 60, 1, 3600);
        SLEEP_CHANCE = b.comment("睡觉时每次尝试触发概率（0~1）").defineInRange("chance", 0.2, 0.0, 1.0);
        SLEEP_COME = b.comment("睡觉动作：come").define("come", true);
        SLEEP_SLEEP2 = b.comment("睡觉动作：sleep2").define("sleep2", true);
        SLEEP_SITUP = b.comment("睡觉动作：situp").define("situp", true);
        b.pop();

        SPEC = b.build();
    }

    public static long getIntervalTicks(String state) {
        switch (state) {
            case "sit":
                return SIT_INTERVAL_SECONDS.get() * 20L;
            case "stand":
                return STAND_INTERVAL_SECONDS.get() * 20L;
            case "sleep":
                return SLEEP_INTERVAL_SECONDS.get() * 20L;
            default:
                return 1200L;
        }
    }

    public static double getChance(String state) {
        switch (state) {
            case "sit":
                return SIT_CHANCE.get();
            case "stand":
                return STAND_CHANCE.get();
            case "sleep":
                return SLEEP_CHANCE.get();
            default:
                return 0.2;
        }
    }

    public static double getCryDamageThreshold() {
        return CryDamageCounter.clampThreshold(CRY_DAMAGE_THRESHOLD.get());
    }

    public static double getInjuredDamageThreshold() {
        return INJURED_DAMAGE_THRESHOLD.get();
    }

    public static boolean isWinefoxLowHealthFoxEnabled() {
        return WINEFOX_LOW_HEALTH_FOX.get();
    }

    public static boolean isAutoPetDefaultEnabled() {
        return AUTO_PET_DEFAULT.get();
    }

    public static boolean isAutoHugDefaultEnabled() {
        return AUTO_HUG_DEFAULT.get();
    }

    public static boolean isOwnerApproachBowEnabled() {
        return ENABLE_OWNER_APPROACH_BOW.get();
    }

    /**
     * 只在已满足原行礼触发条件时选择一次，后续 tick 不再次抽签。
     */
    public static String selectOwnerBowAction(RandomSource random) {
        return switch (OWNER_BOW_MODE.get()) {
            case ORIGINAL -> "maid_bow";
            case KNEEL -> "kneel_bow";
            case RANDOM -> random.nextBoolean() ? "kneel_bow" : "maid_bow";
        };
    }

    public static List<String> getEnabledActions(String state) {
        List<String> list = new ArrayList<>();
        for (String id : ActionCatalog.POOLS.getOrDefault(state, List.of())) {
            if (setting(state, id).get()) list.add(id);
        }
        return list;
    }

    static ForgeConfigSpec.BooleanValue setting(String state, String id) {
        return switch (id) {
            case "come2" -> SIT_COME2;
            case "ha" -> SIT_HA;
            case "tail_peek" -> SIT_PEEK;
            case "tail_drum" -> SIT_DRUM;
            case "tail_tickle" -> SIT_TICKLE;
            case "tastetail" -> SIT_TASTETAIL;
            case "selfpullear" -> "sit".equals(state) ? SIT_SELF_PULL_EAR : STAND_SELF_PULL_EAR;
            case "circledance" -> STAND_CIRCLEDANCE;
            case "!??!" -> STAND_QUESTION;
            case "lean_look" -> STAND_LEAN_LOOK;
            case "achievement_clap" -> STAND_ACHIEVEMENT_CLAP;
            case "terrified" -> STAND_TERRIFIED;
            case "come" -> SLEEP_COME;
            case "sleep2" -> SLEEP_SLEEP2;
            case "situp" -> SLEEP_SITUP;
            default -> throw new IllegalArgumentException("未绑定随机动作配置 " + id);
        };
    }
}
