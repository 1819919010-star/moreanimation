package com.github.JumDa5he.moreanimation.sack;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

public enum MaidSackState {
    NONE, OPEN_ON_ENTITY, CLOSED_ON_ENTITY, CLOSED_PLACED, OPEN_PLACED;

    private static final MaidSackState[] STATES = values();

    public boolean active() {
        return this != NONE;
    }

    public boolean open() {
        return this == OPEN_ON_ENTITY || this == OPEN_PLACED;
    }

    public static MaidSackState fromId(int id) {
        return id >= 0 && id < STATES.length ? STATES[id] : NONE;
    }

    public static MaidSackState of(EntityMaid maid) {
        return maid instanceof Access data ? fromId(data.moreanimation$getSackState()) : NONE;
    }

    static void set(EntityMaid maid, MaidSackState state) {
        ((Access) maid).moreanimation$setSackState((byte) state.ordinal());
    }

    public interface Access {
        byte moreanimation$getSackState();
        void moreanimation$setSackState(byte state);
    }
}
