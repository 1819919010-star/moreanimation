package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.builder.Animation;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.apache.logging.log4j.LogManager;

import java.io.IOException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import static com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones.*;

/**
 * 优先使用本模型加载后的实际轨道。没有 Gecko 片段的后端逐文件读取本模组片段。
 */
final class AnimationTracks {
    private static final Map<Animation, AnimationTracks> BAKED = new WeakHashMap<>();
    private static final Map<ActionCatalog.Source, Map<String, AnimationTracks>> FILES = new EnumMap<>(ActionCatalog.Source.class);
    private static Map<String, AnimationTracks> prepared = Map.of();
    private static final AnimationTracks MISSING = new AnimationTracks(Map.of(), ALL);
    static final AnimationTracks EMPTY = new AnimationTracks(Map.of(), 0);
    private final Map<String, Integer> masks;
    private final int fallback;
    private final boolean rootPosition;
    private AnimationTracks[] stepMasks;

    /** 先转移通道所有权，让没被选中的第一条尾巴继续播放自己的基础动画。 */
    AnimationTracks stepMask(int base) {
        if (base <= 1 || masks.isEmpty()) return this;
        int slot = (base - 1) / 7;
        if (stepMasks == null) stepMasks = new AnimationTracks[9];
        if (stepMasks[slot] == null) {
            var result = new HashMap<>(masks);
            for (int i = 0; i <= 7; i++) {
                String from = i == 0 ? "MTail" : i == 1 ? "Tail" : "Tail" + i;
                int mask = channels(from);
                if (mask == 0) continue;
                result.remove(from);
                result.remove(from.toLowerCase(Locale.ROOT));
                add(result, i == 0 ? "MTail" + (slot + 1) : "Tail" + (base + i - 1), mask);
            }
            stepMasks[slot] = new AnimationTracks(Map.copyOf(result), fallback);
        }
        return stepMasks[slot];
    }

    private AnimationTracks(Map<String, Integer> masks, int fallback) {
        this.masks = masks;
        this.fallback = fallback;
        rootPosition = ((masks.getOrDefault("root", 0) | masks.getOrDefault("mroot", 0)
                | masks.getOrDefault("mallbody", 0) | masks.getOrDefault("allbody", 0)) & POSITION) != 0;
    }

    /** 旧皮肤把坐高写在 Root，新片段可能写在 MAllbody。两者串在同一条父链，整身位移只能算一次。 */
    int baseOverrides(String bone) {
        int mask = channels(bone);
        if (rootPosition && ("root".equalsIgnoreCase(bone) || "mroot".equalsIgnoreCase(bone)
                || "mallbody".equalsIgnoreCase(bone))) mask |= POSITION;
        return mask;
    }

    int channels(String bone) {
        if (masks.isEmpty()) return fallback;
        Integer exact = masks.get(bone);
        return exact != null ? exact : masks.getOrDefault(bone.toLowerCase(Locale.ROOT), fallback);
    }

    static AnimationTracks of(Animation animation) {
        return animation == null ? EMPTY : BAKED.computeIfAbsent(animation, AnimationTracks::compile);
    }

    private static AnimationTracks compile(Animation animation) {
        Map<String, Integer> masks = new HashMap<>();
        for (var bone : animation.boneAnimations) {
            int mask = (bone.rotationKeyFrames.isEmpty() ? 0 : ROTATION)
                    | (bone.positionKeyFrames.isEmpty() ? 0 : POSITION)
                    | (bone.scaleKeyFrames.isEmpty() ? 0 : SCALE);
            add(masks, bone.boneName, mask);
        }
        return new AnimationTracks(Map.copyOf(masks), 0);
    }

    private static void add(Map<String, Integer> masks, String bone, int mask) {
        masks.merge(bone, mask, (a, b) -> a | b);
        masks.merge(bone.toLowerCase(Locale.ROOT), mask, (a, b) -> a | b);
    }

    static AnimationTracks shared(String id) {
        if (id == null || id.isEmpty()) return EMPTY;
        var clip = ActionCatalog.CLIPS.get(id);
        if (clip == null) return EMPTY;
        if (clip.source() == ActionCatalog.Source.MAIN && !prepared.isEmpty()) return prepared.getOrDefault(id, MISSING);
        return FILES.computeIfAbsent(clip.source(), AnimationTracks::read).getOrDefault(id, MISSING);
    }

    private static Map<String, AnimationTracks> read(ActionCatalog.Source source) {
        return read(Minecraft.getInstance().getResourceManager(), source);
    }

    static void install(Map<String, AnimationTracks> main) {
        prepared = main;
        FILES.clear();
    }

    static Map<String, AnimationTracks> read(ResourceManager resources, ActionCatalog.Source source) {
        ResourceLocation file = ModResources.id("animation/" + source.file);
        try (var in = new JsonReader(resources.openAsReader(file))) {
            return readMasks(in);
        } catch (Exception e) {
            LogManager.getLogger().warn("无法读取动作通道 {}，本次加载保留整骨保护", file, e);
            return Map.of();
        }
    }

    /** IK 只需要知道哪些通道受保护，不重复解析整份动画的关键帧和值。 */
    static Map<String, AnimationTracks> readMasks(JsonReader in) throws IOException {
        in.setLenient(true);
        Map<String, AnimationTracks> result = new HashMap<>();
        in.beginObject();
        while (in.hasNext()) {
            if (!"animations".equals(in.nextName())) {
                in.skipValue();
                continue;
            }
            in.beginObject();
            while (in.hasNext()) {
                String action = in.nextName();
                var masks = new HashMap<String, Integer>();
                in.beginObject();
                while (in.hasNext()) {
                    if (!"bones".equals(in.nextName())) {
                        in.skipValue();
                        continue;
                    }
                    in.beginObject();
                    while (in.hasNext()) add(masks, in.nextName(), mask(in));
                    in.endObject();
                }
                in.endObject();
                result.put(action, new AnimationTracks(Map.copyOf(masks), 0));
            }
            in.endObject();
        }
        in.endObject();
        if (in.peek() != JsonToken.END_DOCUMENT) throw new IOException("动画文件尾部数据异常");
        return Map.copyOf(result);
    }

    private static int mask(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.BEGIN_OBJECT) {
            in.skipValue();
            return ALL;
        }
        int mask = 0;
        in.beginObject();
        while (in.hasNext()) {
            mask |= switch (in.nextName()) {
                case "rotation" -> ROTATION;
                case "position" -> POSITION;
                case "scale" -> SCALE;
                default -> ALL;
            };
            in.skipValue();
        }
        in.endObject();
        return mask;
    }

    static void clear() {
        BAKED.clear();
        FILES.clear();
    }
}
