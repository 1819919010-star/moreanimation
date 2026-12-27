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
        check(new HashSet<>(ActionCatalog.EXPRESSIONS).size() == ActionCatalog.EXPRESSIONS.size(), "存在重复的表情抽签项");
        for (var language : List.of("zh_cn", "en_us")) {
            var labels = JsonParser.parseString(Files.readString(root.resolve(
                    "assets/moreanimation/lang/" + language + ".json"))).getAsJsonObject();
            for (var clip : ActionCatalog.CLIPS.values()) {
                if (clip.source() != ActionCatalog.Source.EMOTION3 && clip.source() != ActionCatalog.Source.EMOTION4) continue;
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
        // 基础姿态自身走主控制器，普通动作分通道覆盖。新动作自动继承，不再维护动作名称白名单。
        for (var clip : ActionCatalog.CLIPS.values()) {
            var flags = clip.traits();
            if (!flags.contains(ActionCatalog.Trait.YSM_BODY)) continue;
            boolean base = flags.contains(ActionCatalog.Trait.BASE_POSE);
            check(flags.contains(ActionCatalog.Trait.PARALLEL) != base, "基础层路由错误 " + clip.id());
            check(flags.contains(ActionCatalog.Trait.EXCLUSIVE), "已写通道未独占 " + clip.id());
        }
        check(ActionCatalog.has("CLEANTAIL", ActionCatalog.Trait.PARALLEL), "摸尾巴应保留基础姿态");
        var tails = JsonParser.parseString(Files.readString(root.resolve(
                "assets/moreanimation/animation/tail_actions.animation.json"))).getAsJsonObject()
                .getAsJsonObject("animations");
        check(ActionCatalog.POOLS.get("sit").subList(4, 7).equals(List.of("tail_peek", "tail_drum", "tail_tickle")),
                "终端坐姿掩码位置不符");
        for (String id : tails.keySet()) check(ActionCatalog.has(id, ActionCatalog.Trait.PARALLEL), "缺少基础姿态 " + id);
        check(ActionCatalog.matching(ActionCatalog.Trait.TAIL_STEP).equals(Set.of(
                "tail_step", "step2", "tail_step_tug", "tail_step_break")), "踩尾阶段缺失或混入坐姿");
        for (String id : ActionCatalog.matching(ActionCatalog.Trait.TAIL_STEP)) {
            check(tails.has(id) && ActionCatalog.has(id, ActionCatalog.Trait.YSM_BODY)
                    && ActionCatalog.has(id, ActionCatalog.Trait.INSTANT), "踩尾阶段未接入模型或切换不连贯 " + id);
        }
        check(ActionCatalog.has("tail_step_tug", ActionCatalog.Trait.LOOP)
                && ActionCatalog.has("tail_step_break", ActionCatalog.Trait.HOLD_LAST), "拉扯循环或收尾停帧错误");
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
        ActionPreferences.migrate(old, k -> List.of("come2", "tail_peek", "tail_tickle"));
        check(seated.size() == 3 && seated.contains(StringTag.valueOf("ha"))
                && seated.contains(StringTag.valueOf("tail_tickle")) && seated.contains(StringTag.valueOf("tail_peek")),
                "旧档坐姿升级未保留手动选择");
    }
}
