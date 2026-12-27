package com.github.JumDa5he.moreanimation.sack;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 全服所有维度共用一份在途记录。旧票据仍可放置，但不凭空构造缺失的物品。
 */
final class SackTransitData extends SavedData {
    private record Entry(UUID ticket, CompoundTag item) {
    }

    private final Map<UUID, Entry> packed = new HashMap<>();

    static SackTransitData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(SackTransitData::new, SackTransitData::load, null), "moreanimation_maid_sacks");
    }

    static SackTransitData load(CompoundTag tag, HolderLookup.Provider registries) {
        SackTransitData data = new SackTransitData();
        for (Tag entry : tag.getList("Packed", Tag.TAG_COMPOUND)) {
            CompoundTag pair = (CompoundTag) entry;
            if (!pair.hasUUID("Maid") || !pair.hasUUID("Ticket")) continue;
            data.packed.putIfAbsent(pair.getUUID("Maid"),
                    new Entry(pair.getUUID("Ticket"), pair.getCompound("Item").copy()));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        packed.forEach((maid, entry) -> {
            CompoundTag pair = new CompoundTag();
            pair.putUUID("Maid", maid);
            pair.putUUID("Ticket", entry.ticket());
            if (!entry.item().isEmpty()) pair.put("Item", entry.item().copy());
            entries.add(pair);
        });
        tag.putInt("Version", 2);
        tag.put("Packed", entries);
        return tag;
    }

    List<UUID> ids() {
        return packed.keySet().stream().sorted().toList();
    }

    UUID ticket(UUID maid) {
        Entry entry = packed.get(maid);
        return entry == null ? null : entry.ticket();
    }

    boolean hasSnapshot(UUID maid) {
        Entry entry = packed.get(maid);
        return entry != null && !entry.item().isEmpty();
    }

    CompoundTag snapshot(UUID maid) {
        Entry entry = packed.get(maid);
        return entry == null ? new CompoundTag() : entry.item().copy();
    }

    boolean register(UUID maid, UUID ticket, CompoundTag item) {
        if (item.isEmpty() || packed.putIfAbsent(maid, new Entry(ticket, item.copy())) != null) return false;
        setDirty();
        return true;
    }

    boolean matches(UUID maid, UUID ticket) {
        return ticket.equals(ticket(maid));
    }

    boolean replace(UUID maid, UUID expected, UUID replacement, CompoundTag item) {
        if (expected.equals(replacement) || !matches(maid, expected) || item.isEmpty() || packed.get(maid).item().isEmpty())
            return false;
        packed.put(maid, new Entry(replacement, item.copy()));
        setDirty();
        return true;
    }

    void finish(UUID maid, UUID ticket) {
        if (matches(maid, ticket)) {
            packed.remove(maid);
            setDirty();
        }
    }
}
