package com.github.JumDa5he.moreanimation.compat.animation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog.Source.*;
import static com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog.Trait.*;

/**
 * 片段定义只读。这里的时间是普通播放的默认刻数，拥抱、循环及收尾由发起会话指定实际窗口。
 */
public final class ActionCatalog {
    public enum Source {
        MAIN("unknown"),
        REACTIONS("clapandfear"),
        FORM("compat"),
        HAND("hold_hand"),
        KNEEL("kneel_retch"),
        PLAYER("player_hold_hand"),
        THUNDER("thunder_curl_sleep"),
        TAIL_ACTIONS("tail_actions"),
        FLICK("wine_fox_flick"),
        EMOTION3("wine_fox_emotion3"),
        EMOTION4("wine_fox_emotion4"),
        HAIR("hair_struggle"),
        FEAR_HUG("winefox_hug");

        public final String file;

        Source(String file) {
            this.file = file + ".animation.json";
        }

        public boolean expressionFile() {
            return this == EMOTION3 || this == EMOTION4;
        }
    }

    public enum Trait {
        PARALLEL, LOOP, HOLD_LAST, SLEEP, SEATED, BASE_POSE, EXCLUSIVE, INSTANT, YSM_BODY, YSM_FACE, PAIR, TAIL_STEP, FLICK_REACTION
    }

    public record Clip(Source source, String id, int ticks, Set<Trait> traits) {
        public Clip {
            traits = Set.copyOf(traits);
            if (ticks < 1 || id.isBlank() || traits.contains(LOOP) && traits.contains(HOLD_LAST)) {
                throw new IllegalArgumentException("片段定义冲突 " + id);
            }
        }
    }

    public static final String LEAN = "lean_look";
    public static final String LEAN_LEFT = "animation.wine_fox.lean_look_left";
    public static final String LEAN_RIGHT = "animation.wine_fox.lean_look_right";
    public static final String HAIR_STRUGGLE = "hair_struggle";
    public static final List<String> HIT_REACTIONS = List.of("afraid", "ref_plead", "ref_grin", "ref_blank");
    public static final List<String> EXPRESSIONS;
    public static final Map<String, List<String>> POOLS;
    public static final Map<String, Clip> CLIPS;

    static {
        Map<String, List<String>> pools = new LinkedHashMap<>();
        pools.put("stand", List.of("circledance", "!??!", LEAN, "selfpullear", "achievement_clap", "terrified"));
        pools.put("sit", List.of("come2", "ha", "tastetail", "selfpullear", "tail_peek", "tail_drum", "tail_tickle"));
        pools.put("sleep", List.of("come", "sleep2", "situp"));
        POOLS = Collections.unmodifiableMap(pools);
        Map<String, Clip> clips = new LinkedHashMap<>();
        put(clips, MAIN, "!??!", 30, LOOP, YSM_BODY);
        put(clips, MAIN, "CLEANTAIL", 90, LOOP, YSM_BODY);
        put(clips, MAIN, "game_lost2", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "sleep2", 130, LOOP, SLEEP, YSM_BODY);
        put(clips, MAIN, "game_win2", 100);
        put(clips, MAIN, "morebeg", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "tastetail", 145, SEATED, YSM_BODY);
        put(clips, MAIN, "catchbyhook", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "eattail", 100, LOOP, SEATED, YSM_BODY);
        put(clips, MAIN, "hurt", 100, YSM_BODY);
        put(clips, MAIN, "kowtow", 60, YSM_BODY);
        put(clips, MAIN, "drowning", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "tailcircle", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "tailpull", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "circledance", 90, LOOP, YSM_BODY);
        put(clips, MAIN, "hugtogether", 94, YSM_BODY, PAIR);
        for (String role : List.of("_a", "_b")) {
            put(clips, FEAR_HUG, "hug_shiver" + role, 80, LOOP, INSTANT, YSM_BODY, PAIR);
            put(clips, FEAR_HUG, "hug_sit" + role, 80, LOOP, INSTANT, SEATED, YSM_BODY, PAIR);
            put(clips, FEAR_HUG, "hug_look" + role, 80, HOLD_LAST, INSTANT, SEATED, YSM_BODY, PAIR);
        }
        put(clips, MAIN, "situp", 400, LOOP, SLEEP, YSM_BODY);
        put(clips, MAIN, "pray", 60, YSM_BODY);
        put(clips, MAIN, "sneak2", 100);
        put(clips, MAIN, "come", 200, LOOP, SLEEP, YSM_BODY);
        put(clips, MAIN, "come2", 100, LOOP, SEATED, YSM_BODY);
        put(clips, MAIN, "jump2", 100);
        put(clips, MAIN, "ear_pull_left", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "ear_pull_right", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "weidu", 100, PARALLEL, LOOP, SEATED, BASE_POSE, YSM_BODY);
        put(clips, MAIN, "ha", 120, LOOP, SEATED, YSM_BODY);
        put(clips, MAIN, "dance1", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "watchtombstone", 10, YSM_BODY);
        put(clips, MAIN, "veryangry", 100, YSM_FACE);
        put(clips, MAIN, "wuyu", 100, YSM_FACE);
        put(clips, MAIN, "sosad", 100, YSM_FACE);
        put(clips, MAIN, "provoke", 100, YSM_FACE);
        put(clips, MAIN, "lips", 100, LOOP, YSM_BODY, YSM_FACE);
        put(clips, MAIN, "sneer", 100, YSM_FACE);
        put(clips, MAIN, "dizziness", 100, YSM_FACE);
        put(clips, MAIN, "hang", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "kuang", 100, YSM_FACE);
        put(clips, MAIN, "refuse", 20, YSM_BODY);
        put(clips, MAIN, "pet_reaction", 64, YSM_BODY, PAIR);
        put(clips, MAIN, "maid_bow", 48, YSM_BODY);
        put(clips, MAIN, "death_fall", 28, SLEEP, YSM_BODY);
        put(clips, MAIN, "death_drown", 72, SLEEP, YSM_BODY);
        put(clips, MAIN, "death_burn", 56, SLEEP, YSM_BODY);
        put(clips, MAIN, "death_ranged", 32, SLEEP, YSM_BODY);
        put(clips, MAIN, "fear_retreat_fall", 50, YSM_BODY);
        put(clips, MAIN, "injured_kneel", 60, YSM_BODY);
        put(clips, MAIN, "pet_reaction_hold", 30, LOOP, YSM_BODY, PAIR);
        put(clips, MAIN, "pet_other_head", 30, LOOP, YSM_BODY, PAIR);
        put(clips, MAIN, "pet_other_head_raise", 16, YSM_BODY, PAIR);
        put(clips, MAIN, "sit2", 100, PARALLEL, LOOP, SEATED, BASE_POSE, YSM_BODY);
        put(clips, MAIN, "cold_hug_shiver", 12, LOOP, YSM_BODY);
        put(clips, MAIN, "ground_hurt", 20, LOOP, YSM_BODY);
        put(clips, MAIN, "moresleep2", 100, LOOP, SLEEP, BASE_POSE);
        put(clips, MAIN, "moresleep3", 100, LOOP, SLEEP, BASE_POSE);
        put(clips, MAIN, "moresleep4", 100, LOOP, SLEEP, BASE_POSE, YSM_BODY);
        put(clips, MAIN, "moresleep5", 100, LOOP, SLEEP, BASE_POSE, YSM_BODY);
        put(clips, MAIN, "moresleep6", 100, LOOP, SLEEP, BASE_POSE, YSM_BODY);
        put(clips, MAIN, "kick_butt", 20, YSM_BODY);
        put(clips, MAIN, "kick_launch_front", 400, LOOP, YSM_BODY);
        put(clips, MAIN, "water_shake", 34, YSM_BODY);
        put(clips, MAIN, "beg3", 10, LOOP);
        put(clips, MAIN, "beg2", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "broken_leg_crawl", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "uhoh", 100, YSM_FACE);
        put(clips, MAIN, "fallen_broken_leg", 100, LOOP, YSM_BODY);
        put(clips, MAIN, "slapright", 100, INSTANT, YSM_BODY);
        put(clips, MAIN, "slapleft", 100, INSTANT, YSM_BODY);
        put(clips, MAIN, LEAN_LEFT, 100, YSM_BODY);
        put(clips, MAIN, LEAN_RIGHT, 100, YSM_BODY);
        put(clips, MAIN, "afraid", 100, LOOP, YSM_BODY, YSM_FACE);
        put(clips, MAIN, "selfpullear", 100, LOOP, INSTANT, YSM_BODY);
        put(clips, MAIN, "miyan", 100, YSM_FACE);
        put(clips, MAIN, "chijing", 100, YSM_FACE);
        put(clips, MAIN, "huoda", 100, YSM_FACE);
        put(clips, MAIN, "nanshou", 100, YSM_FACE);
        put(clips, REACTIONS, "achievement_clap", 92, INSTANT, YSM_BODY);
        put(clips, REACTIONS, "terrified", 100, INSTANT, YSM_BODY);
        put(clips, FORM, "moreanimation_keep_human", 100);
        put(clips, FORM, "moreanimation_force_fox", 100);
        put(clips, HAND, "hand_hold_front_start", 32, INSTANT, YSM_BODY);
        put(clips, HAND, "hand_hold_front_hold", 100, LOOP, INSTANT, YSM_BODY);
        put(clips, HAND, "hand_hold_front_end", 25, INSTANT, YSM_BODY);
        put(clips, HAND, "hand_hold_rejected", 93, INSTANT, YSM_BODY);
        put(clips, KNEEL, "kneel_bow", 78, HOLD_LAST, INSTANT, YSM_BODY);
        put(clips, KNEEL, "retch", 144, INSTANT, YSM_BODY);
        put(clips, KNEEL, "gunpoint_fear", 96, HOLD_LAST, INSTANT, YSM_BODY);
        put(clips, PLAYER, "player_hand_hold_start", 32);
        put(clips, PLAYER, "player_hand_hold_hold", 100, LOOP);
        put(clips, PLAYER, "player_hand_hold_end", 25);
        put(clips, THUNDER, "thunder_curl_sleep", 80, LOOP, SLEEP, INSTANT, YSM_BODY);
        put(clips, FLICK, "flick_light", 28, HOLD_LAST, INSTANT, YSM_BODY, FLICK_REACTION);
        put(clips, FLICK, "flick_rub", 77, HOLD_LAST, INSTANT, YSM_BODY, FLICK_REACTION);
        put(clips, FLICK, "flick_fall", 119, HOLD_LAST, INSTANT, YSM_BODY, FLICK_REACTION);
        put(clips, TAIL_ACTIONS, "tail_peek", 86, LOOP, SEATED, YSM_BODY);
        put(clips, TAIL_ACTIONS, "tail_drum", 77, LOOP, SEATED, YSM_BODY);
        put(clips, TAIL_ACTIONS, "tail_tickle", 87, LOOP, SEATED, YSM_BODY);
        put(clips, TAIL_ACTIONS, "tail_step", 30, HOLD_LAST, INSTANT, YSM_BODY, TAIL_STEP);
        put(clips, TAIL_ACTIONS, "step2", 35, LOOP, INSTANT, YSM_BODY, TAIL_STEP);
        // 拉扯原片首尾相同，按原速循环到切换阶段。最后一段播完留在末帧，等待玩家松脚。
        put(clips, TAIL_ACTIONS, "tail_step_tug", 107, LOOP, INSTANT, YSM_BODY, TAIL_STEP);
        put(clips, TAIL_ACTIONS, "tail_step_break", 309, HOLD_LAST, INSTANT, YSM_BODY, TAIL_STEP);
        put(clips, EMOTION3, "nose_tip", 56, LOOP, YSM_FACE);
        put(clips, EMOTION3, "fake_sleep", 76, LOOP, YSM_FACE);
        put(clips, EMOTION3, "side_eye", 64, LOOP, YSM_FACE);
        put(clips, EMOTION3, "sneeze", 68, LOOP, YSM_FACE);
        put(clips, EMOTION3, "stifle_laugh", 72, LOOP, YSM_FACE);
        put(clips, EMOTION3, "snack_call", 64, LOOP, YSM_FACE);
        put(clips, EMOTION3, "sour", 56, LOOP, YSM_FACE);
        put(clips, EMOTION3, "caught", 72, LOOP, YSM_FACE);
        put(clips, EMOTION3, "hold_tears", 76, LOOP, YSM_FACE);
        put(clips, EMOTION4, "ref_plead", 84, LOOP, YSM_BODY, YSM_FACE);
        put(clips, EMOTION4, "ref_grin", 72, LOOP, YSM_BODY, YSM_FACE);
        put(clips, EMOTION4, "ref_blank", 96, LOOP, YSM_BODY, YSM_FACE);
        put(clips, EMOTION4, "whimper", 72, LOOP, YSM_FACE);
        put(clips, EMOTION4, "timid_peek", 84, LOOP, YSM_FACE);
        put(clips, EMOTION4, "bite_lip", 68, LOOP, YSM_FACE);
        put(clips, EMOTION4, "tiny_please", 88, LOOP, YSM_FACE);
        put(clips, EMOTION4, "brave_smile", 92, LOOP, YSM_FACE);
        put(clips, EMOTION4, "avert_gaze", 96, LOOP, YSM_FACE);
        put(clips, EMOTION4, "sob_hard", 76, LOOP, YSM_FACE);
        put(clips, EMOTION4, "stunned", 80, LOOP, YSM_FACE);
        put(clips, EMOTION4, "heart_sinks", 100, LOOP, YSM_FACE);
        put(clips, EMOTION4, "recoil", 72, LOOP, YSM_FACE);
        put(clips, EMOTION4, "weak_no", 76, LOOP, YSM_FACE);
        put(clips, EMOTION4, "talk_back", 72, LOOP, YSM_FACE);
        put(clips, EMOTION4, "sulk", 84, LOOP, YSM_FACE);
        put(clips, HAIR, HAIR_STRUGGLE, 58, LOOP, INSTANT, YSM_BODY);
        CLIPS = Collections.unmodifiableMap(clips);
        // 旧终端按钮保持原顺序。整份表情文件按登记顺序追加，抽签和终端共用同一份列表。
        var expressions = new ArrayList<>(List.of("veryangry", "wuyu", "sosad", "provoke", "lips", "sneer",
                "dizziness", "kuang", "uhoh", "miyan", "chijing", "huoda", "nanshou"));
        for (Clip clip : clips.values()) if (clip.source().expressionFile()) expressions.add(clip.id());
        EXPRESSIONS = List.copyOf(expressions);
    }

    private ActionCatalog() {
    }

    private static void put(Map<String, Clip> index, Source source, String id, int duration, Trait... traits) {
        var flags = EnumSet.noneOf(Trait.class);
        Collections.addAll(flags, traits);
        // 身体动作默认覆盖基础姿态上的已写通道。动作控制器与基础层同时求值，同一通道只能由一个片段写入。
        boolean body = source != PLAYER && source != FORM && (!flags.contains(YSM_FACE) || flags.contains(YSM_BODY));
        if (body) {
            flags.add(EXCLUSIVE);
            if (!flags.contains(BASE_POSE)) flags.add(PARALLEL);
        }
        Clip clip = new Clip(source, id, duration, flags);
        if (index.putIfAbsent(id, clip) != null) throw new IllegalStateException("重复片段 " + id);
    }

    public static boolean fearHug(String id) {
        Clip clip = CLIPS.get(id);
        return clip != null && clip.source() == Source.FEAR_HUG;
    }

    public static boolean seatedBase(String id) {
        return has(id, BASE_POSE) && has(id, SEATED);
    }

    public static boolean has(String id, Trait trait) {
        Clip clip = CLIPS.get(id);
        return clip != null && clip.traits().contains(trait);
    }

    public static Set<String> matching(Trait trait) {
        return CLIPS.values().stream().filter(c -> c.traits().contains(trait)).map(Clip::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    public static int duration(String id) {
        Clip clip = CLIPS.get(id);
        return clip == null ? 100 : clip.ticks();
    }

    public static boolean allowed(String pool, String id) {
        return POOLS.getOrDefault(pool, List.of()).contains(id);
    }
}
