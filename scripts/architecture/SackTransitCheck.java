package com.github.JumDa5he.moreanimation.sack;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.UUID;

public final class SackTransitCheck {
    private static void check(boolean result) {
        if (!result) throw new AssertionError("麻袋票据或快照不一致");
    }

    public static void main(String[] args) {
        UUID maid = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        CompoundTag payload = new CompoundTag();
        payload.putString("id", "moreanimation:filled_maid_sack");
        CompoundTag data = new CompoundTag();
        ListTag list = new ListTag();
        var pair = new CompoundTag();
        pair.putUUID("Maid", maid);
        pair.putUUID("Ticket", first);
        list.add(pair);
        data.put("Packed", list);
        var legacy = SackTransitData.load(data, null);
        check(legacy.matches(maid, first) && legacy.snapshot(maid).isEmpty());
        check(!legacy.replace(maid, first, second, payload));
        var fresh = new SackTransitData();
        check(fresh.register(maid, first, payload) && !fresh.register(maid, second, payload));
        payload.putString("id", "changed");
        var restored = SackTransitData.load(fresh.save(new CompoundTag(), null), null);
        check(restored.snapshot(maid).getString("id").equals("moreanimation:filled_maid_sack"));
        check(!restored.replace(maid, second, first, payload));
        check(restored.replace(maid, first, second, payload));
        restored.finish(maid, first);
        check(!restored.matches(maid, first) && restored.matches(maid, second));
        restored.finish(maid, second);
        check(restored.ids().isEmpty());
        System.out.println("PASS 麻袋旧票据、独立快照、重载、补发和重复结算");
    }
}
