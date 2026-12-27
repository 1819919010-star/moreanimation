package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record GroomingInput(int kind, UUID session, int revision, int sequence, int part, float x, float y, float z)
        implements ServerCommand {
    public static final Type<GroomingInput> TYPE = new Type<>(ModResources.id("grooming_input"));
    public static final StreamCodec<FriendlyByteBuf, GroomingInput> STREAM_CODEC =
            StreamCodec.ofMember(GroomingInput::encode, GroomingInput::new);

    @Override
    public Type<GroomingInput> type() {
        return TYPE;
    }

    public static final int TOGGLE = 0, EXIT = 1, READY = 2, STROKE = 3, MODEL_UNAVAILABLE = 4, HEARTBEAT = 5;
    public static final int FLIP = 6, DRAG = 7, RELEASE = 8, PIN = 9, SELECT_TOOL = 10, BEGIN_ROTATION = 11, ROTATE = 12;

    public GroomingInput(FriendlyByteBuf buf) {
        this(buf.readInt(), buf.readUUID(), buf.readInt(), buf.readInt(), buf.readInt(),
                buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeInt(kind);
        buf.writeUUID(session);
        buf.writeInt(revision);
        buf.writeInt(sequence);
        buf.writeInt(part);
        buf.writeFloat(x);
        buf.writeFloat(y);
        buf.writeFloat(z);
    }

    @Override
    public boolean wellFormed() {
        return kind >= TOGGLE && kind <= ROTATE && revision >= 0 && sequence >= 0
                && Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z);
    }

    public boolean vectorWithin(float maxSquared) {
        return x * x + y * y + z * z <= maxSquared;
    }

    @Override
    public void apply(ServerPlayer player) {
        GroomingSession.input(player, this);
    }
}
