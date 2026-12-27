package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog.Source;
import com.github.JumDa5he.moreanimation.compat.animation.StandingHandAnimations;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.client.resource.GeckoModelLoader;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.Animation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.keyframe.BoneAnimation;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.file.AnimationFile;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * 复用 TLM 的反序列化器。除必须统一的片段外，优先使用皮肤已经提供的动作。
 */
public final class GeckoClipLibrary {
    private static final Logger LOG = LogManager.getLogger();
    private static final Set<String> UNIFIED = Set.of(
            "achievement_clap", "terrified", "thunder_curl_sleep", "miyan", "chijing", "huoda", "nanshou",
            "kneel_bow", "retch", "gunpoint_fear", "CLEANTAIL",
            "flick_light", "flick_rub", "flick_fall",
            "tail_step", "step2", "tail_step_tug", "tail_step_break", "tail_peek", "tail_drum", "tail_tickle");
    private static final List<Source> SHARED = List.of(
            Source.MAIN, Source.FORM, Source.REACTIONS, Source.THUNDER, Source.KNEEL, Source.TAIL_ACTIONS, Source.FLICK,
            Source.EMOTION3, Source.EMOTION4, Source.HAIR, Source.FEAR_HUG);
    private static final Set<String> LEGACY_MODELS = Set.of("geckolib:winefox", "geckolib:winefox_blue");
    private static AnimationFile shared;
    private static AnimationFile legacy;

    private GeckoClipLibrary() {
    }

    public static synchronized void reload() {
        shared = null;
        legacy = null;
        ProtectedExpressionBones.reload();
    }

    public static synchronized void merge(ResourceLocation model, AnimationFile target) {
        if (shared == null) shared = load();
        shared.animations().forEach((name, clip) -> {
            var entry = ActionCatalog.CLIPS.get(name);
            if (UNIFIED.contains(name) || ActionCatalog.HAIR_STRUGGLE.equals(name)
                    || entry != null && (entry.source().expressionFile() || entry.source() == Source.FEAR_HUG)
                    || !target.animations().containsKey(name)) {
                target.putAnimation(name, clip);
            }
        });

        if (!LEGACY_MODELS.contains(model.toString())) return;
        if (legacy == null) legacy = read("dismember.condition.animation.json");
        legacy.animations().forEach((name, clip) -> {
            if (!target.animations().containsKey(name)) target.putAnimation(name, clip);
        });
    }

    private static AnimationFile load() {
        AnimationFile result = new AnimationFile();
        for (Source source : SHARED) {
            read(source.file).animations().forEach((name, clip) -> {
                if (source == Source.TAIL_ACTIONS || source == Source.FLICK || source == Source.HAIR
                        || source == Source.FEAR_HUG) addBodyAlias(clip);
                result.putAnimation(name, clip);
            });
        }
        read(Source.HAND.file).animations().forEach((name, clip) -> {
            if (StandingHandAnimations.ACTIONS.contains(name)) result.putAnimation(name, clip);
        });
        LOG.info("加载了 {} 个女仆共用片段", result.animations().size());
        return result;
    }

    // Gecko 按大小写查骨。迷你酒狐用 MAllBody，位置和转身必须走同一个控制器、同一条时间线。
    // 只在载入共用片段时补一次引用，自带双通道的资源包仍按原始关键帧播放。
    static void addBodyAlias(Animation clip) {
        BoneAnimation body = null;
        for (var bone : clip.boneAnimations) {
            if ("MAllBody".equals(bone.boneName)) return;
            if ("MAllbody".equals(bone.boneName)) body = bone;
        }
        if (body != null) clip.boneAnimations.add(new BoneAnimation("MAllBody",
                body.rotationKeyFrames, body.positionKeyFrames, body.scaleKeyFrames));
    }

    private static AnimationFile read(String file) {
        var id = ModResources.id("animation/" + file);
        var result = new AnimationFile();
        try (var stream = Minecraft.getInstance().getResourceManager().open(id)) {
            GeckoModelLoader.mergeAnimationFile(stream, result);
            return result;
        } catch (IOException | RuntimeException error) {
            LOG.warn("读取女仆动作文件 {} 失败，其余资源继续加载", id, error);
            return new AnimationFile();
        }
    }
}
