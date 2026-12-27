package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 从动作登记表按来源文件加载，单个片段格式错误不牵连其他文件和程序化动作。
 */
public final class YsmClipLibrary {
    private static final Logger LOG = LogManager.getLogger();
    private static final Map<ActionCatalog.Source, Set<String>> GROUPS = new EnumMap<>(ActionCatalog.Source.class);
    private static final Map<ActionCatalog.Source, Map<String, YsmAnimationClip>> FILES = new EnumMap<>(ActionCatalog.Source.class);
    private static final Set<String> FAILED = new HashSet<>();

    static {
        for (var clip : ActionCatalog.CLIPS.values()) {
            if (clip.source() == ActionCatalog.Source.PLAYER || clip.traits().contains(ActionCatalog.Trait.YSM_BODY)
                    || clip.traits().contains(ActionCatalog.Trait.YSM_FACE)) {
                GROUPS.computeIfAbsent(clip.source(), key -> new HashSet<>()).add(clip.id());
            }
        }
    }

    public static YsmAnimationClip get(String id) {
        var clip = ActionCatalog.CLIPS.get(id);
        if (clip == null || FAILED.contains(id) || !GROUPS.containsKey(clip.source())) return null;
        var ready = YsmIkResources.clip(id);
        if (ready != null) return ready;
        return FILES.computeIfAbsent(clip.source(), YsmClipLibrary::read).get(id);
    }

    private static Map<String, YsmAnimationClip> read(ActionCatalog.Source source) {
        ResourceLocation path = ModResources.id("animation/" + source.file);
        try (var reader = Minecraft.getInstance().getResourceManager().openAsReader(path)) {
            // 已经在重载期间完成的表情和手部轨道不再保留第二份。其余动作仍按来源文件一次读入。
            var requested = new HashSet<>(GROUPS.get(source));
            requested.removeIf(id -> YsmIkResources.clip(id) != null);
            var clips = YsmAnimationClip.readSelected(reader, requested, YsmClipLibrary::reject);
            for (var id : requested) {
                var clip = clips.get(id);
                if (clip == null && !FAILED.contains(id)) LOG.warn("YSM 缺少片段 {}，文件 {}", id, path);
                if (clip != null && !clip.omittedFeatures.isEmpty()) {
                    LOG.debug("YSM 片段 {} 未使用的轨道属性 {}", id, clip.omittedFeatures);
                }
            }
            return clips;
        } catch (IOException | RuntimeException ex) {
            LOG.warn("读取 YSM 片段文件 {} 失败，其余文件继续播放", path, ex);
            return Map.of();
        }
    }

    static void reject(String id, Throwable error) {
        if (FAILED.add(id)) LOG.warn("跳过本次资源加载中无法采样的 YSM 片段 {}", id, error);
    }

    static void clear() {
        FILES.clear();
        FAILED.clear();
    }

    private YsmClipLibrary() {
    }
}
