package com.github.JumDa5he.moreanimation.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.file.Files;

/**
 * 自动邀请只读逻辑服务端的配置快照。重新加载时保留已进入梳毛的会话。
 */
@EventBusSubscriber(modid = "moreanimation")
public final class AutoGroomConfig {
    private static final Logger LOGGER = LogManager.getLogger();
    private static final String KEY_ENABLED = "enableAutoGroomRequest";
    private static final String KEY_INTERVAL = "autoGroomRequestCheckIntervalMinutes";
    private static final String KEY_CHANCE = "autoGroomRequestChancePercent";

    public record Snapshot(long revision, boolean enabled, int minutes, int chance) {
        public long intervalTicks() {
            return minutes * 1200L;
        }

        public boolean invites() {
            return enabled && chance > 0;
        }
    }

    private static final Snapshot DEFAULTS = new Snapshot(0, true, 1, 50);
    private static volatile Snapshot current = DEFAULTS;
    private static volatile ModConfig loaded;

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.IntValue INTERVAL;
    public static final ModConfigSpec.IntValue CHANCE;

    static {
        var defaults = legacyDefaults();
        var builder = new ModConfigSpec.Builder();
        builder.push("grooming");
        ENABLED = builder.comment("休息日程自动梳毛邀请。关闭不影响已开始的正式梳毛。")
                .translation("config.moreanimation." + KEY_ENABLED)
                .define(KEY_ENABLED, defaults.enabled());
        INTERVAL = builder.comment("检查与请求结束冷却的分钟数。全新安装默认为 1。")
                .translation("config.moreanimation." + KEY_INTERVAL)
                .defineInRange(KEY_INTERVAL, defaults.minutes(), 1, 60);
        CHANCE = builder.comment("资格通过后的概率。全新安装默认为 50，零关闭自动邀请。")
                .translation("config.moreanimation." + KEY_CHANCE)
                .defineInRange(KEY_CHANCE, defaults.chance(), 0, 100);
        builder.pop();
        SPEC = builder.build();
    }

    private AutoGroomConfig() {
    }

    public static Snapshot snapshot() {
        return current;
    }

    /**
     * 旧文件只用于生成默认值，现有服务端文件优先。
     */
    private static Snapshot legacyDefaults() {
        var file = FMLPaths.CONFIGDIR.get().resolve("moreanimation-common.toml");
        if (!Files.isRegularFile(file)) return DEFAULTS;
        try (var config = CommentedFileConfig.of(file)) {
            config.load();
            return read(config);
        } catch (RuntimeException e) {
            LOGGER.warn("无法读取旧版自动梳毛设置，将使用默认值", e);
            return DEFAULTS;
        }
    }

    private static Snapshot read(UnmodifiableConfig data) {
        Object enabled = data.get("grooming." + KEY_ENABLED);
        Object minutes = data.get("grooming." + KEY_INTERVAL);
        Object chance = data.get("grooming." + KEY_CHANCE);
        return new Snapshot(0, enabled instanceof Boolean b ? b : DEFAULTS.enabled(),
                minutes instanceof Number n ? Math.clamp(n.longValue(), 1, 60) : DEFAULTS.minutes(),
                chance instanceof Number n ? Math.clamp(n.longValue(), 0, 100) : DEFAULTS.chance());
    }

    private static void publish(ModConfig config) {
        if (config.getType() != ModConfig.Type.SERVER || config.getSpec() != SPEC) return;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        server.execute(() -> {
            // 文件监视线程可能在存档退出时投递任务，不能带到下一个存档。
            if (server != ServerLifecycleHooks.getCurrentServer() || config.getLoadedConfig() == null) return;
            var next = new Snapshot(current.revision(), ENABLED.get(), INTERVAL.get(), CHANCE.get());
            // 管理命令与文件监听可能先后报告同一次修改。相同设置不重置邀请的调度时间。
            if (config == loaded && current.equals(next)) return;
            loaded = config;
            current = new Snapshot(next.revision() + 1, next.enabled(), next.minutes(), next.chance());
            LOGGER.info("[auto-groom-config] revision={} enabled={} intervalMinutes={} chancePercent={}",
                    current.revision(), current.enabled(), current.minutes(), current.chance());
        });
    }

    @SubscribeEvent
    public static void load(ModConfigEvent.Loading event) {
        publish(event.getConfig());
    }

    @SubscribeEvent
    public static void reload(ModConfigEvent.Reloading event) {
        publish(event.getConfig());
    }

    @SubscribeEvent
    public static void unload(ModConfigEvent.Unloading event) {
        if (loaded != event.getConfig()) return;
        loaded = null;
        current = DEFAULTS;
    }

    @EventBusSubscriber(modid = "moreanimation")
    public static final class Command {
        @SubscribeEvent
        public static void register(RegisterCommandsEvent event) {
            event.getDispatcher().register(Commands.literal("moreanimation")
                    .then(Commands.literal("reloadconfig").requires(source -> source.hasPermission(2))
                            .executes(context -> reloadFile(context.getSource()))));
        }

        private static int reloadFile(CommandSourceStack source) {
            var config = loaded;
            if (config == null || config.getLoadedConfig() == null || !Files.isRegularFile(config.getFullPath())) {
                source.sendFailure(Component.translatable("message.moreanimation.config.unavailable"));
                return 0;
            }
            try (var file = CommentedFileConfig.of(config.getFullPath())) {
                file.load();
                SPEC.correct(file);
                var next = read(file);
                // 全部读完再更新指定字段，不清空 NeoForge 正在管理的配置树。
                ENABLED.set(next.enabled());
                INTERVAL.set(next.minutes());
                CHANCE.set(next.chance());
                publish(config);
                source.sendSuccess(() -> Component.translatable("message.moreanimation.config.reloaded"), true);
                return 1;
            } catch (RuntimeException error) {
                source.sendFailure(Component.translatable("message.moreanimation.config.failed"));
                LOGGER.error("自动梳毛配置重载失败", error);
                return 0;
            }
        }
    }
}
