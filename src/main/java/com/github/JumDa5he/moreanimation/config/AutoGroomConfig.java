package com.github.JumDa5he.moreanimation.config;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.server.ServerLifecycleHooks;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** 仅服务器发布不可变快照，客户端本地配置不参与邀请调度。 */
@Mod.EventBusSubscriber(modid="moreanimation",bus=Mod.EventBusSubscriber.Bus.MOD)
public final class AutoGroomConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.IntValue INTERVAL,CHANCE;
    public record Snapshot(long revision,boolean enabled,int minutes,int chance) {public long intervalTicks(){return minutes*1200L;}}
    private static volatile Snapshot current=new Snapshot(0,true,1,50);
    private static ModConfig loaded;
    static {
        boolean enabled=true;int interval=1,chance=50;
        // 首次生成独立服务端配置时继承旧文件中已经填写的值，不覆盖已有服务端文件。
        var legacy=FMLPaths.CONFIGDIR.get().resolve("moreanimation-common.toml");
        if(java.nio.file.Files.isRegularFile(legacy))try(var c=CommentedFileConfig.of(legacy)){
            c.load();Object e=c.get("grooming.enableAutoGroomRequest"),i=c.get("grooming.autoGroomRequestCheckIntervalMinutes"),p=c.get("grooming.autoGroomRequestChancePercent");
            if(e instanceof Boolean b)enabled=b;if(i instanceof Number n)interval=Math.max(1,Math.min(60,n.intValue()));if(p instanceof Number n)chance=Math.max(0,Math.min(100,n.intValue()));
        }
        var b=new ForgeConfigSpec.Builder();b.push("grooming");
        ENABLED=b.comment("休息日程自动梳毛邀请；服务端权威，关闭不影响已开始的正式梳毛").define("enableAutoGroomRequest",enabled);
        INTERVAL=b.comment("检查与请求结束冷却的分钟数；全新安装默认为1").defineInRange("autoGroomRequestCheckIntervalMinutes",interval,1,60);
        CHANCE=b.comment("资格通过后的概率；全新安装默认为50，零关闭自动邀请").defineInRange("autoGroomRequestChancePercent",chance,0,100);
        b.pop();SPEC=b.build();
    }
    public static Snapshot snapshot(){return current;}
    private static void publish(ModConfig config){
        var server=ServerLifecycleHooks.getCurrentServer();if(server==null)return;
        server.execute(()->{loaded=config;current=new Snapshot(current.revision()+1,ENABLED.get(),INTERVAL.get(),CHANCE.get());
            org.apache.logging.log4j.LogManager.getLogger().info("[auto-groom-config] revision={} enabled={} intervalMinutes={} chancePercent={}",current.revision(),current.enabled(),current.minutes(),current.chance());});
    }
    @SubscribeEvent public static void load(ModConfigEvent.Loading e){if(e.getConfig().getType()==ModConfig.Type.SERVER&&e.getConfig().getSpec()==SPEC)publish(e.getConfig());}
    @SubscribeEvent public static void reload(ModConfigEvent.Reloading e){if(e.getConfig().getType()==ModConfig.Type.SERVER&&e.getConfig().getSpec()==SPEC)publish(e.getConfig());}
    @SubscribeEvent public static void unload(ModConfigEvent.Unloading e){if(e.getConfig()==loaded)loaded=null;}
    @Mod.EventBusSubscriber(modid="moreanimation")
    public static final class Command {
        @SubscribeEvent public static void register(RegisterCommandsEvent e){e.getDispatcher().register(Commands.literal("moreanimation").then(Commands.literal("reloadconfig").requires(s->s.hasPermission(2)).executes(c->{
            if(loaded==null||!(loaded.getConfigData() instanceof CommentedFileConfig file)){c.getSource().sendFailure(Component.translatable("message.moreanimation.config.unavailable"));return 0;}
            try{file.load();SPEC.correct(file);SPEC.afterReload();publish(loaded);c.getSource().sendSuccess(()->Component.translatable("message.moreanimation.config.reloaded"),true);return 1;}
            catch(RuntimeException ex){c.getSource().sendFailure(Component.translatable("message.moreanimation.config.failed"));org.apache.logging.log4j.LogManager.getLogger().error("自动梳毛配置重载失败",ex);return 0;}
        })));}
    }
}
