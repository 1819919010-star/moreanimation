package com.github.JumDa5he.moreanimation.compat.animation;

import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ActionCatalogCheck {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws IOException {
        var root = Path.of(System.getProperty("moreanimation.project"), "src/main/resources");
        var ids = new HashSet<String>();
        for (var source : ActionCatalog.Source.values()) {
            var folder = source == ActionCatalog.Source.MAIN
                    ? "tlm_custom_pack/touhou_little_maid-1.0.0/assets/mypack/animation"
                    : "assets/moreanimation/animation";
            var file = root.resolve(folder).resolve(source.file);
            var sections = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("animations");
            for (String id : sections.keySet()) {
                check(ids.add(id), "同名片段未处理 " + id);
                var clip = ActionCatalog.CLIPS.get(id);
                check(clip != null && clip.source() == source && clip.ticks() > 0, "资源映射错误 " + id);
                if (source == ActionCatalog.Source.FEAR_HUG) {
                    var animation = sections.getAsJsonObject(id);
                    var head = animation.getAsJsonObject("bones").getAsJsonObject("Head");
                    var offset = head.getAsJsonArray("position");
                    check(offset.size() == 3 && offset.get(0).getAsDouble() == 0 && offset.get(1).getAsDouble() == 0
                            && offset.get(2).getAsDouble() == 0, "相拥时头部应以颈部为支点 " + id);
                    check(animation.get("animation_length").getAsDouble() * 20 == clip.ticks()
                            && head.getAsJsonObject("rotation").size() > 1, "相拥头部关键帧或时长异常 " + id);
                }
            }
        }
        check(ids.equals(ActionCatalog.CLIPS.keySet()), "资源与目录不一致");
        check(ids.containsAll(ActionCatalog.EXPRESSIONS) && ids.contains(ActionCatalog.LEAN_LEFT)
                && ids.contains(ActionCatalog.LEAN_RIGHT), "表情或歪头片段缺失");
        check(ActionCatalog.EXPRESSIONS.size() == 38, "终端表情总数与动画池不符");
        check(new HashSet<>(ActionCatalog.EXPRESSIONS).size() == ActionCatalog.EXPRESSIONS.size(), "存在重复的表情抽签项");
        for (var language : List.of("zh_cn", "en_us")) {
            var labels = JsonParser.parseString(Files.readString(root.resolve(
                    "assets/moreanimation/lang/" + language + ".json"))).getAsJsonObject();
            for (var clip : ActionCatalog.CLIPS.values()) {
                if (!clip.source().expressionFile()) continue;
                check(ActionCatalog.EXPRESSIONS.contains(clip.id()) && clip.traits().contains(ActionCatalog.Trait.YSM_FACE)
                        && labels.has("gui.moreanimation.action." + clip.id()), "表情池或终端缺失 " + clip.id());
            }
            check(labels.has("key.moreanimation.hair_pull"), "抓发按键缺少翻译 " + language);
        }
        check(ActionCatalog.HIT_REACTIONS.equals(List.of("afraid", "ref_plead", "ref_grin", "ref_blank")), "受击表情池异常");
        for (String id : ActionCatalog.HIT_REACTIONS)
            check(ActionCatalog.has(id, ActionCatalog.Trait.YSM_BODY) && ActionCatalog.has(id, ActionCatalog.Trait.LOOP), "受击反馈缺失 " + id);
        check(ActionCatalog.seatedBase("weidu") && ActionCatalog.seatedBase("sit2"), "坐下姿势丢失");
        check(ActionCatalog.has(ActionCatalog.HAIR_STRUGGLE, ActionCatalog.Trait.PARALLEL)
                && ActionCatalog.has(ActionCatalog.HAIR_STRUGGLE, ActionCatalog.Trait.LOOP), "抓发循环或通道覆盖异常");
        for (var pool : ActionCatalog.POOLS.values()) {
            for (var id : pool) check(id.equals(ActionCatalog.LEAN) || ids.contains(id), "随机动作缺失 " + id);
        }
        check(List.copyOf(ActionCatalog.POOLS.keySet()).equals(List.of("stand", "sit", "sleep")), "菜单顺序已改变");
        check(StandingHandAnimations.ticks(1) == 32 && StandingHandAnimations.ticks(2) == 100
                && StandingHandAnimations.ticks(3) == 25, "牵手阶段时长不符");
        check(ActionCatalog.matching(ActionCatalog.Trait.PAIR).equals(Set.of(
                        "pet_other_head_raise", "pet_other_head", "pet_reaction", "pet_reaction_hold", "hugtogether",
                        "hug_shiver_a", "hug_shiver_b", "hug_sit_a", "hug_sit_b", "hug_look_a", "hug_look_b")),
                "配对保护范围与会话动作不一致");
        for (String group : List.of("hug_shiver", "hug_sit", "hug_look")) {
            for (String role : List.of("_a", "_b")) {
                String id = group + role;
                var clip = ActionCatalog.CLIPS.get(id);
                check(clip.source() == ActionCatalog.Source.FEAR_HUG && clip.ticks() == 80
                        && clip.traits().contains(ActionCatalog.Trait.YSM_BODY)
                        && clip.traits().contains(ActionCatalog.Trait.SEATED) == !group.equals("hug_shiver")
                        && clip.traits().contains(group.equals("hug_look")
                            ? ActionCatalog.Trait.HOLD_LAST : ActionCatalog.Trait.LOOP), "相拥姿态或时长异常 " + id);
                check(ActionCatalog.POOLS.values().stream().noneMatch(pool -> pool.contains(id)),
                        "相拥片段不能单独抽取 " + id);
            }
        }
        check(ActionCatalog.has("CLEANTAIL", ActionCatalog.Trait.YSM_BODY)
                && ActionCatalog.has("!??!", ActionCatalog.Trait.PARALLEL), "特殊片段不可用");
        check(ActionCatalog.has("game_lost2", ActionCatalog.Trait.LOOP)
                && ActionCatalog.has("kneel_bow", ActionCatalog.Trait.HOLD_LAST), "循环或末帧策略丢失");
        for (var action : java.util.List.of("kneel_bow", "retch")) {
            check(ActionCatalog.has(action, ActionCatalog.Trait.PARALLEL)
                    && ActionCatalog.has(action, ActionCatalog.Trait.INSTANT)
                    && ActionCatalog.has(action, ActionCatalog.Trait.YSM_BODY), "跪拜和呕吐需要首帧对时 " + action);
        }
        check(ActionCatalog.has("beg3", ActionCatalog.Trait.LOOP) && ActionCatalog.duration("beg3") == 10
                && ActionCatalog.has("sit2", ActionCatalog.Trait.PARALLEL), "1.21 的片段或并行姿态丢失");
        // 以片段用途反推完整集合，避免只检查数量时一增一减互相掩盖。
        var base = Set.of("sit2", "weidu", "moresleep2", "moresleep3", "moresleep4", "moresleep5", "moresleep6");
        check(ActionCatalog.matching(ActionCatalog.Trait.BASE_POSE).equals(base), "基础姿态集合错误");
        var bodies = new HashSet<>(ids);
        bodies.removeAll(Set.of("player_hand_hold_start", "player_hand_hold_hold", "player_hand_hold_end",
                "moreanimation_keep_human", "moreanimation_force_fox", "veryangry", "wuyu", "sosad", "provoke",
                "sneer", "dizziness", "kuang", "uhoh", "miyan", "chijing", "huoda", "nanshou"));
        for (var clip : ActionCatalog.CLIPS.values()) {
            if (clip.source().expressionFile() && !ActionCatalog.HIT_REACTIONS.contains(clip.id()))
                bodies.remove(clip.id());
        }
        check(ActionCatalog.matching(ActionCatalog.Trait.EXCLUSIVE).equals(bodies), "身体动作已写通道必须独占");
        bodies.removeAll(base);
        bodies.addAll(Set.of("sit2", "weidu"));
        check(ActionCatalog.matching(ActionCatalog.Trait.PARALLEL).equals(bodies), "并行通道缺失或错误接管基础姿态");
        check(ActionCatalog.duration("CLEANTAIL") == 90 && ActionCatalog.has("CLEANTAIL", ActionCatalog.Trait.LOOP),
                "摸尾巴的收尾时间不符");
        check(ActionCatalog.has("CLEANTAIL", ActionCatalog.Trait.PARALLEL), "摸尾巴应保留基础姿态");
        var tails = JsonParser.parseString(Files.readString(root.resolve(
                "assets/moreanimation/animation/tail_actions.animation.json"))).getAsJsonObject()
                .getAsJsonObject("animations");
        check(ActionCatalog.POOLS.get("sit").subList(4, 7).equals(List.of("tail_peek", "tail_drum", "tail_tickle")),
                "终端坐姿掩码位置不符");
        for (String id : tails.keySet()) check(ActionCatalog.has(id, ActionCatalog.Trait.PARALLEL), "缺少基础姿态 " + id);
        check(tails.keySet().equals(Set.of("tail_step", "step2", "tail_step_tug", "tail_step_break", "tail_peek", "tail_drum", "tail_tickle")),
                "尾巴片段清单不符");
        check(ActionCatalog.duration("tail_peek") == 86 && ActionCatalog.duration("tail_drum") == 77
                && ActionCatalog.duration("tail_tickle") == 87, "坐姿动作时长不符");
        for (var id : tails.keySet()) {
            var clip = ActionCatalog.CLIPS.get(id);
            boolean press = ActionCatalog.has(id, ActionCatalog.Trait.TAIL_STEP);
            boolean hold = "tail_step".equals(id) || "tail_step_break".equals(id);
            check(clip.traits().contains(ActionCatalog.Trait.YSM_BODY)
                    && clip.traits().contains(ActionCatalog.Trait.SEATED) != press
                    && clip.traits().contains(ActionCatalog.Trait.INSTANT) == press
                    && clip.traits().contains(ActionCatalog.Trait.HOLD_LAST) == hold
                    && clip.traits().contains(ActionCatalog.Trait.LOOP) != hold, "片段播放规则 " + id);
        }
        check(ActionCatalog.matching(ActionCatalog.Trait.TAIL_STEP).equals(Set.of(
                "tail_step", "step2", "tail_step_tug", "tail_step_break")), "踩尾阶段有误");
        check(ActionCatalog.matching(ActionCatalog.Trait.FLICK_REACTION).equals(Set.of(
                "flick_light", "flick_rub", "flick_fall")), "额头反应有误");
        check(ActionCatalog.duration("tail_step_tug") == 107 && ActionCatalog.duration("tail_step_break") == 309,
                "踩尾后续时长有误");
        var step = tails.getAsJsonObject("step2");
        check(step.get("loop").getAsBoolean() && step.get("animation_length").getAsDouble() == 1.75
                && ActionCatalog.duration("step2") == 35 && ActionCatalog.duration("tail_step") == 30, "踩尾循环时长不符");
        var bones = step.getAsJsonObject("bones");
        for (var bone : tails.getAsJsonObject("tail_step").getAsJsonObject("bones").entrySet()) {
            for (var channel : bone.getValue().getAsJsonObject().entrySet()) {
                var track = bones.getAsJsonObject(bone.getKey()).get(channel.getKey());
                if (!channel.getValue().isJsonObject()) {
                    check(channel.getValue().equals(track), "常量轨道丢失");
                    continue;
                }
                var keys = track.getAsJsonObject();
                check(keys.has("0.0") && keys.has("1.75"), "缺少截取边界");
                for (var entry : channel.getValue().getAsJsonObject().entrySet()) {
                    var time = new java.math.BigDecimal(entry.getKey()).subtract(new java.math.BigDecimal("1.5"));
                    if (time.signum() > 0 && time.doubleValue() < 1.75)
                        check(entry.getValue().equals(keys.get(Double.toString(time.doubleValue()))), "循环关键帧错位");
                }
            }
        }
        migration();
        System.out.println("PASS " + ids.size() + " 个片段，" + ActionCatalog.Source.values().length + " 个资源文件，偏好迁移和动作阶段");
    }

    private static void migration() {
        String stand = "moreanimation_enabled_stand";
        String sit = "moreanimation_enabled_sit";
        CompoundTag tag = new CompoundTag();
        var original = new ListTag();
        original.add(StringTag.valueOf("!??!"));
        original.add(StringTag.valueOf("external_action"));
        tag.put(stand, original);
        tag.put(sit, new ListTag());
        tag.putBoolean("moreanimation_lean_look_pool_v1", true);
        ActionPreferences.migrate(tag, ActionCatalog.POOLS::get);
        var values = tag.getList(stand, Tag.TAG_STRING);
        check(!values.contains(StringTag.valueOf("lean_look")) && values.contains(StringTag.valueOf("external_action")),
                "已关闭或其他模组的动作被改写");
        check(values.contains(StringTag.valueOf("selfpullear")) && tag.getList(sit, Tag.TAG_STRING).isEmpty(), "旧档候选迁移错误");
        values.remove(StringTag.valueOf("selfpullear"));
        var after = tag.copy();
        ActionPreferences.migrate(tag, category -> {
            throw new AssertionError("重复迁移 " + category);
        });
        check(after.equals(tag), "重复进入更改了配置");
        var old = new CompoundTag();
        old.putInt("moreanimation_action_pool_version", 1);
        var seated = new ListTag();
        seated.add(StringTag.valueOf("ha"));
        old.put(sit, seated);
        old.put(stand, original.copy());
        old.put("moreanimation_enabled_sleep", new ListTag());
        ActionPreferences.migrate(old, k -> List.of("come2", "tail_peek", "tail_tickle"));
        check(seated.size() == 3 && seated.contains(StringTag.valueOf("ha"))
                && seated.contains(StringTag.valueOf("tail_tickle")) && seated.contains(StringTag.valueOf("tail_peek")),
                "旧档坐姿升级未保留手动选择");
        check(old.getInt("moreanimation_action_pool_version") == 2 && old.get(stand).equals(original)
                && old.getList("moreanimation_enabled_sleep", Tag.TAG_STRING).isEmpty(), "升级改写了其他姿势");
        var blank = new CompoundTag();
        blank.putInt("moreanimation_action_pool_version", 1);
        blank.put(sit, new ListTag());
        ActionPreferences.migrate(blank, ActionCatalog.POOLS::get);
        check(blank.getList(sit, Tag.TAG_STRING).isEmpty(), "全关坐姿被重新开启");
    }
}
