package com.github.JumDa5he.moreanimation.compat.animation;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/** 仅在可爱互动补丁注册抓取时接入，直接查询补丁，不缓存玩家、实体或松手时间。 */
public final class CutePatchGrab {
    private static volatile Queries queries;

    private record Queries(Predicate<EntityMaid> active, Function<Player, EntityMaid> grabbed) {
    }

    private CutePatchGrab() {
    }

    public static void bind(Predicate<EntityMaid> active, Function<Player, EntityMaid> grabbed) {
        queries = new Queries(active, grabbed);
    }

    public static boolean active(EntityMaid maid) {
        var source = queries;
        return source != null && source.active.test(maid);
    }

    public static boolean holding(Player player) {
        var source = queries;
        return source != null && player != null && source.grabbed.apply(player) != null;
    }

    static boolean holding(EntityMaid maid, UUID player) {
        return queries != null && player != null && holding(maid.level().getPlayerByUUID(player));
    }
}
