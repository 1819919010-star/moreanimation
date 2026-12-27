package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog.Source;
import com.github.JumDa5he.moreanimation.core.ModResources;
import net.minecraft.server.packs.resources.ResourceManager;
import org.apache.logging.log4j.LogManager;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只准备拎起、碰撞表情和牵手需要的资源。准备阶段不读取实体、模型实例或当前绘制状态。 */
public final class YsmIkResources {
    private static Map<String, YsmAnimationClip> ready = Map.of();
    private final Map<String, YsmAnimationClip> clips;
    private final List<YsmTailAnchors.Profile> tails;

    private YsmIkResources(Map<String, YsmAnimationClip> clips, List<YsmTailAnchors.Profile> tails) {
        this.clips = clips;
        this.tails = tails;
    }

    public static YsmIkResources prepare(ResourceManager manager) {
        Map<String, YsmAnimationClip> clips = new HashMap<>();
        // 同屏旁观女仆也可能切换表情。仅预读主文件内的表情，避免普通表情在抓取时触发整份动作文件解析。
        read(manager, Source.MAIN, ActionCatalog.matching(ActionCatalog.Trait.YSM_FACE), clips);
        read(manager, Source.HAND, Set.of("hand_hold_front_start", "hand_hold_front_hold",
                "hand_hold_front_end", "hand_hold_rejected"), clips);
        read(manager, Source.PLAYER, Set.of("player_hand_hold_start", "player_hand_hold_hold", "player_hand_hold_end"), clips);
        List<YsmTailAnchors.Profile> tails = null;
        try {
            tails = YsmTailAnchors.read(manager);
        } catch (IOException | RuntimeException ex) {
            LogManager.getLogger().warn("未能提前读取尾链资料，首次使用时重新核对", ex);
        }
        return new YsmIkResources(Map.copyOf(clips), tails);
    }

    private static void read(ResourceManager manager, Source source, Set<String> actions,
                             Map<String, YsmAnimationClip> clips) {
        try (var reader = manager.openAsReader(ModResources.id("animation/" + source.file))) {
            clips.putAll(YsmAnimationClip.readSelected(reader, actions,
                    (id, error) -> LogManager.getLogger().debug("预读片段 {} 失败，保留按需加载", id, error)));
        } catch (IOException | RuntimeException ex) {
            LogManager.getLogger().debug("未能预读 {}，保留按需加载", source.file, ex);
        }
    }

    public static void install(YsmIkResources prepared) {
        ready = prepared == null ? Map.of() : prepared.clips;
        if (prepared == null || prepared.tails == null) YsmTailAnchors.clear();
        else YsmTailAnchors.install(prepared.tails);
    }

    /** 与女仆共用重载和按需兜底，玩家手臂首次出现在镜头中时不再单独解析文件。 */
    public static YsmAnimationClip playerClip(int phase) {
        return YsmClipLibrary.get(switch (phase) {
            case 1 -> "player_hand_hold_start";
            case 2 -> "player_hand_hold_hold";
            default -> "player_hand_hold_end";
        });
    }

    static YsmAnimationClip clip(String id) {
        return ready.get(id);
    }
}
