package com.github.JumDa5he.moreanimation.compat.animation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 服务端主线程上的参与者索引。只保存身份和会话描述，不持有世界或实体。
 */
public final class SessionIndex<T> {
    private record Claim<T>(UUID token, UUID player, T value) {
    }

    private final Map<UUID, Claim<T>> maids = new HashMap<>();
    private final Map<UUID, UUID> players = new HashMap<>();

    public T get(UUID maid) {
        var entry = maids.get(maid);
        return entry == null ? null : entry.value();
    }

    public UUID heldBy(UUID player) {
        return players.get(player);
    }

    public boolean claim(UUID maid, UUID token, UUID player, T value) {
        Objects.requireNonNull(maid);
        Objects.requireNonNull(token);
        Objects.requireNonNull(value);
        if (maids.containsKey(maid) || player != null && players.containsKey(player)) return false;
        maids.put(maid, new Claim<>(token, player, value));
        if (player != null) players.put(player, maid);
        return true;
    }

    public boolean claimPair(UUID first, UUID second, UUID token, T value) {
        Objects.requireNonNull(first);
        Objects.requireNonNull(second);
        if (first.equals(second) || maids.containsKey(first) || maids.containsKey(second)) return false;
        var pair = new Claim<>(Objects.requireNonNull(token), null, Objects.requireNonNull(value));
        maids.put(first, pair);
        maids.put(second, pair);
        return true;
    }

    public T release(UUID maid, UUID token) {
        var claim = maids.get(maid);
        if (claim == null || !claim.token().equals(token)) return null;
        maids.remove(maid);
        if (claim.player() != null) players.remove(claim.player(), maid);
        return claim.value();
    }

    public List<UUID> participants() {
        return List.copyOf(maids.keySet());
    }

    public boolean isEmpty() {
        return maids.isEmpty();
    }

    public void clear() {
        maids.clear();
        players.clear();
    }
}
