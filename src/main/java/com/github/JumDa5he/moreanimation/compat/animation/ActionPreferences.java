package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.JumDa5he.moreanimation.config.MoreAnimationConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 只有服务端加载旧档和用户更改选项可以写入。查询时允许尚未初始化的女仆直接继承配置。
 */
public final class ActionPreferences {
    private static final String PREFIX = "moreanimation_enabled_";
    private static final String VERSION = "moreanimation_action_pool_version";

    private ActionPreferences() {
    }

    public static void initialize(EntityMaid maid) {
        if (!maid.level().isClientSide) migrate(maid.getPersistentData(), MoreAnimationConfig::getEnabledActions);
    }

    static void migrate(CompoundTag data, Function<String, List<String>> defaults) {
        int version = data.getInt(VERSION);
        if (version >= 2) return;
        for (String category : ActionCatalog.POOLS.keySet()) {
            if (version >= 1 && !"sit".equals(category)) continue;
            String key = PREFIX + category;
            List<String> configured = defaults.apply(category);
            if (!data.contains(key, Tag.TAG_LIST)) {
                ListTag initial = new ListTag();
                configured.forEach(id -> initial.add(StringTag.valueOf(id)));
                data.put(key, initial);
            } else {
                ListTag old = data.getList(key, Tag.TAG_STRING);
                if (old.isEmpty()) continue;
                if ("stand".equals(category)) {
                    upgrade(data, old, configured, "lean_look", ActionCatalog.LEAN);
                    upgrade(data, old, configured, "selfpullear", "selfpullear");
                    upgrade(data, old, configured, "mood_reaction", "achievement_clap", "terrified");
                } else if ("sit".equals(category)) {
                    if (version < 1) upgrade(data, old, configured, "selfpullear_sit", "selfpullear");
                    upgrade(data, old, configured, "tail_idle", "tail_peek", "tail_drum", "tail_tickle");
                }
            }
        }
        data.putInt(VERSION, 2);
    }

    private static void upgrade(CompoundTag data, ListTag old, List<String> configured, String revision, String... ids) {
        if (data.getBoolean("moreanimation_" + revision + "_pool_v1")) return;
        for (String id : ids) {
            StringTag value = StringTag.valueOf(id);
            if (configured.contains(id) && !old.contains(value)) old.add(value);
        }
    }

    static List<String> enabled(EntityMaid maid, String category) {
        var data = maid.getPersistentData();
        String key = PREFIX + category;
        if (!data.contains(key, Tag.TAG_LIST)) return MoreAnimationConfig.getEnabledActions(category);
        var result = new ArrayList<String>();
        ListTag list = data.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            String id = list.getString(i);
            if (ActionCatalog.allowed(category, id) && !result.contains(id)) result.add(id);
        }
        return result;
    }

    static boolean enabled(EntityMaid maid, String category, String id) {
        if (!ActionCatalog.allowed(category, id)) return false;
        var data = maid.getPersistentData();
        String key = PREFIX + category;
        return data.contains(key, Tag.TAG_LIST) ? data.getList(key, Tag.TAG_STRING).contains(StringTag.valueOf(id))
                : MoreAnimationConfig.getEnabledActions(category).contains(id);
    }

    static void set(EntityMaid maid, String category, String id, boolean enabled) {
        if (!ActionCatalog.allowed(category, id) || maid.level().isClientSide) return;
        initialize(maid);
        ListTag list = maid.getPersistentData().getList(PREFIX + category, Tag.TAG_STRING);
        StringTag value = StringTag.valueOf(id);
        if (enabled && !list.contains(value)) list.add(value);
        if (!enabled) list.removeIf(value::equals);
    }
}
